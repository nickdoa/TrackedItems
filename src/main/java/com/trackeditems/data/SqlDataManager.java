package com.trackeditems.data;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.config.StorageSettings;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Local read cache with a serial JDBC worker. A failed exchange retains pending changes for retry. */
public final class SqlDataManager extends DataManager {
    private final TrackedItemsPlugin plugin;
    private final StorageSettings settings;
    private final SqlCatalog store;
    private final Object io = new Object();
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("TrackedItems-SQL").factory());
    private final AtomicBoolean queued = new AtomicBoolean();
    private final Map<Integer, SqlCatalog.Write> pending = new HashMap<>();
    private final ArrayDeque<Integer> available = new ArrayDeque<>();
    private record Demand(int count, Runnable ready) {}
    private final Map<UUID, Demand> waiting = new HashMap<>();
    private volatile boolean running;
    private long cursor;
    private volatile Consumer<Map<Integer, TrackedItem>> cleanup = ignored -> {};
    private long nextWarning;

    public SqlDataManager(TrackedItemsPlugin plugin, StorageSettings settings) {
        super(plugin);
        this.plugin = plugin;
        this.settings = settings;
        this.store = new SqlCatalog(plugin.getDataFolder().toPath(), settings);
    }

    @Override public void load() {
        synchronized (io) {
            if (running) {
                throw new IllegalStateException("SQL storage is already running.");
            }
            try {
                store.initialize(() -> {
                    if (Files.notExists(plugin.getDataFolder().toPath().resolve("data.yml"))) {
                        return new SqlCatalog.Seed(1, List.of());
                    }
                    DataManager yaml = new DataManager(plugin);
                    yaml.load();
                    return new SqlCatalog.Seed(yaml.nextIdForImport(), yaml.getAllSorted());
                });
                exchange();
                running = true;
                plugin.getLogger().info("Loaded " + size() + " items from " + settings.type() + ".");
            } catch (SQLException | RuntimeException ex) {
                store.close();
                throw new IllegalStateException("Cannot load " + settings.type() + " catalog. Check integrations.yml.", ex);
            }
        }
    }

    public void start(Consumer<Map<Integer, TrackedItem>> cleanup) {
        this.cleanup = cleanup;
        worker.scheduleWithFixedDelay(this::save, settings.syncSeconds(), settings.syncSeconds(), TimeUnit.SECONDS);
    }

    @Override public synchronized int tryReserve() {
        return available.isEmpty() ? -1 : available.removeFirst();
    }

    @Override public int reserveNextId() {
        try {
            return store.reserve(1);
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not reserve an ID.", ex);
        }
    }

    @Override public synchronized void requestIds(UUID player, int count, Runnable ready) {
        if (!running || count < 1) {
            return;
        }
        boolean launch = waiting.isEmpty();
        waiting.put(player, new Demand(count, ready));
        if (launch) {
            worker.execute(this::allocate);
        }
    }

    private void allocate() {
        Map<UUID, Demand> requests;
        int count;
        synchronized (this) {
            requests = Map.copyOf(waiting);
            waiting.clear();
            count = requests.values().stream().mapToInt(Demand::count).sum() - available.size();
        }
        try {
            if (count > 0) {
                int first = store.reserve(count);
                synchronized (this) {
                    for (int i = 0; i < count; i++) {
                        available.add(first + i);
                    }
                }
            }
            // Re-scan the actual inventory on the player thread. Never keep slot numbers across a DB round trip.
            if (running) {
                requests.values().forEach(request -> request.ready().run());
            }
        } catch (SQLException ex) {
            warn(ex); // The next normal scan retries. The physical items are still templates.
        }
    }

    @Override public synchronized void put(TrackedItem item) {
        if (has(item.getId())) {
            throw new IllegalArgumentException("Duplicate tracked item ID.");
        }
        super.put(item);
        pending.put(item.getId(), SqlCatalog.Write.capture(item, true));
    }

    @Override public synchronized void ownerChanged(TrackedItem item) {
        int id = item.getId();
        if (get(id) == item) {
            super.ownerChanged(item);
            var previous = pending.get(id);
            pending.put(id, SqlCatalog.Write.capture(item, previous != null && previous.insert()));
        }
    }

    @Override public synchronized void requestSave() {
        if (running && queued.compareAndSet(false, true)) {
            worker.execute(() -> {
                queued.set(false);
                save();
            });
        }
    }

    /** Run administrative mutations in order with other writes, never on the player thread. */
    public synchronized void submit(Runnable edit) {
        if (running) {
            worker.execute(edit);
        }
    }

    @Override public boolean save() {
        synchronized (io) {
            if (!running) {
                return false;
            }
            try {
                exchange();
                return true;
            } catch (SQLException | RuntimeException ex) {
                warn(ex);
                return false;
            }
        }
    }

    private synchronized void warn(Exception ex) {
        if (System.currentTimeMillis() >= nextWarning) {
            nextWarning = System.currentTimeMillis() + 60000;
            plugin.getLogger().severe("SQL synchronization failed (" + ex.getClass().getSimpleName()
                    + "). Check database connectivity. Pending changes will be retried while the server is running.");
        }
    }

    /** Called under the I/O lock. Hold the region-facing monitor only to capture and apply changes. */
    private void exchange() throws SQLException {
        Map<Integer, SqlCatalog.Write> batch;
        synchronized (this) {
            batch = Map.copyOf(pending);
        }
        List<SqlCatalog.Change> changes = store.exchange(cursor, List.copyOf(batch.values()));
        Map<Integer, TrackedItem> removed = new HashMap<>();
        synchronized (this) {
            for (var row : changes) {
                int id = row.id();
                TrackedItem old = get(id);
                var current = pending.get(id);
                if (row.item() == null) {
                    pending.remove(id);
                    if (old != null) {
                        removed.put(id, super.remove(id));
                    }
                } else if (current != null && current != batch.get(id)) {
                    // The local item changed again while its previous owner was being written.
                    pending.put(id, SqlCatalog.Write.capture(old, false));
                } else {
                    pending.remove(id);
                    if (old == null || !row.item().getOwnership().equals(old.getOwnership())
                            || !row.item().getOriginalOwnerName().equals(old.getOriginalOwnerName())) {
                        super.put(row.item());
                    }
                }
                cursor = Math.max(cursor, row.revision());
            }
        }
        if (!removed.isEmpty() && running) {
            cleanup.accept(removed);
        }
    }

    @Override public TrackedItem remove(int id) {
        return removeChecked(id, null);
    }

    @Override public TrackedItem removeChecked(int id, @Nullable TrackedItem.Ownership expected) {
        if (id < 1) {
            return null;
        }
        synchronized (io) {
            try {
                exchange();
                synchronized (this) {
                    TrackedItem item = get(id);
                    if (item == null || (expected != null && item.getOwnership() != expected)) {
                        return null;
                    }
                }
                if (store.retire(id, cursor) == 0) {
                    return null;
                }
                synchronized (this) {
                    pending.remove(id);
                    return super.remove(id);
                }
            } catch (SQLException ex) {
                throw new StorageUnavailable(ex);
            }
        }
    }

    @Override public int clearAll() { return drain().size(); }

    @Override public Map<Integer, TrackedItem> drain() {
        synchronized (io) {
            try {
                exchange();
                store.retire(0, cursor);
                synchronized (this) {
                    // Preserve any fresh claims that arrived after the last exchange.
                    Map<Integer, TrackedItem> removed = new HashMap<>(super.drain());
                    pending.entrySet().removeIf(entry -> !entry.getValue().insert());
                    for (int id : pending.keySet()) {
                        super.put(removed.remove(id));
                    }
                    return Map.copyOf(removed);
                }
            } catch (SQLException ex) {
                throw new StorageUnavailable(ex);
            }
        }
    }

    public static final class StorageUnavailable extends RuntimeException {
        StorageUnavailable(SQLException cause) { super(cause); }
    }

    @Override public void close() {
        synchronized (this) {
            running = false;
            worker.shutdown();
        }
        try {
            if (!worker.awaitTermination(8, TimeUnit.SECONDS)) {
                worker.shutdownNow();
            }
        } catch (InterruptedException ex) {
            worker.shutdownNow();
            Thread.currentThread().interrupt();
        }
        synchronized (io) {
            try {
                if (!pending.isEmpty()) {
                    exchange();
                }
            } catch (SQLException | RuntimeException ex) {
                plugin.getLogger().severe("Could not flush pending SQL changes on shutdown. Check the database.");
            } finally {
                store.close();
            }
        }
    }
}
