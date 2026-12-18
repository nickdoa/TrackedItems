package com.trackeditems.data;

import com.trackeditems.TrackedItemsPlugin;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Persists tracked item records to {@code data.yml} so the catalog survives
 * server restarts. Holds the in-memory map of id &rarr; {@link TrackedItem} and
 * the counter for the next id to hand out.
 */
public class DataManager {

    private final TrackedItemsPlugin plugin;
    private final File file;

    // Region threads use this manager's monitor for compound catalog operations.
    private Map<Integer, TrackedItem> items = new LinkedHashMap<>();
    private List<TrackedItem> sorted;
    private long catalogVersion;
    private Runnable pendingSave;
    private boolean loaded;
    private int nextId = 1;

    // Capture state under the catalog monitor, then serialize writes separately.
    private final Object diskLock = new Object();
    private long snapshotId;
    private long writtenId;

    private record SavedItem(int id, UUID originalOwner, String originalName, long originalTimestamp,
                             TrackedItem.Ownership owner, String snapshot, String lastName) {
        SavedItem(TrackedItem item) {
            this(item.getId(), item.getOriginalOwner(), item.getOriginalOwnerName(), item.getOriginalTimestamp(),
                    item.getOwnership(), item.getSnapshotBase64(), item.getLastName());
        }
    }

    public DataManager(TrackedItemsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    /** Loads (or creates) data.yml into memory. */
    public synchronized void load() {
        if (pendingSave != null) {
            pendingSave.run();
            pendingSave = null;
        }
        synchronized (diskLock) {
            writtenId = ++snapshotId; // Invalidate any captures from before the reload.
            loadCatalog();
        }
    }

    private void loadCatalog() {
        catalogVersion++;
        loaded = false;
        items.clear();
        sorted = null;
        nextId = 1;

        if (Files.notExists(file.toPath())) {
            loaded = true;
            if (!save()) {
                loaded = false;
                throw new IllegalStateException("Could not create " + file);
            }
            return;
        }

        // loadConfiguration() silently returns an empty config on parse errors.
        // Fail closed so even onDisable cannot overwrite a damaged catalog.
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
            if (!yaml.isInt("next-id") || yaml.getInt("next-id") < 1
                    || (yaml.contains("items") && !yaml.isConfigurationSection("items"))) {
                throw new IllegalArgumentException("Invalid next-id or items section");
            }
            nextId = yaml.getInt("next-id");
            ConfigurationSection records = yaml.getConfigurationSection("items");
            if (records != null) {
                for (String key : records.getKeys(false)) {
                    ConfigurationSection section = records.getConfigurationSection(key);
                    if (section == null || !section.isInt("id") || section.getInt("id") < 1
                            || !key.equals(Integer.toString(section.getInt("id")))) {
                        throw new IllegalArgumentException("Invalid tracked item ID at items." + key);
                    }
                    TrackedItem record = read(section);
                    items.put(record.getId(), record);
                    nextId = Math.max(nextId, Math.incrementExact(record.getId()));
                }
            }
        } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
            throw new IllegalStateException("Cannot load " + file + ". Fix the file before restarting.", ex);
        }
        loaded = true;
        plugin.getLogger().info("Loaded " + items.size() + " tracked item(s); next id = " + nextId + ".");
    }

    private TrackedItem read(ConfigurationSection s) {
        int id = s.getInt("id");

        UUID originalOwner = UUID.fromString(s.getString("original-owner-uuid"));
        String originalOwnerName = s.getString("original-owner-name", "Unknown");
        long originalTimestamp = s.getLong("original-timestamp", System.currentTimeMillis());

        UUID currentOwner = null;
        String currentOwnerUuid = s.getString("current-owner-uuid", "");
        if (currentOwnerUuid != null && !currentOwnerUuid.isEmpty()) {
            currentOwner = UUID.fromString(currentOwnerUuid);
        }
        String currentOwnerName = s.getString("current-owner-name", null);
        long currentTimestamp = s.getLong("current-timestamp", originalTimestamp);

        String snapshot = TrackedItem.upgradeSnapshot(s.getString("snapshot", ""));
        String lastName = s.getString("last-name", "");

        return new TrackedItem(id, originalOwner, originalOwnerName, originalTimestamp,
                currentOwner, currentOwnerName, currentTimestamp, snapshot, lastName);
    }

    /** Combine all inventory changes in a tick into a single catalog write. */
    public synchronized void requestSave() {
        if (loaded && pendingSave == null) {
            long requestedAt = snapshotId;
            pendingSave = plugin.getTasks().later(() -> save(requestedAt));
        }
    }

    /** Flush explicitly, including any changes waiting for the next tick. */
    public boolean save() {
        return save(null);
    }

    private boolean save(@Nullable Long requestedAt) {
        final long version;
        final int next;
        final List<SavedItem> records;
        synchronized (this) {
            if (!loaded) {
                return false;
            }
            if (requestedAt != null && requestedAt != snapshotId) {
                return true; // Already flushed while the callback was starting.
            }
            if (requestedAt == null && pendingSave != null) {
                pendingSave.run();
            }
            pendingSave = null;
            version = ++snapshotId;
            next = nextId;
            records = items.values().stream().map(SavedItem::new).toList();
        }

        synchronized (diskLock) {
            // Another region may have finished writing a newer snapshot first.
            if (version <= writtenId) {
                return true;
            }
            try {
                writeCatalog(next, records);
                writtenId = version;
                return true;
            } catch (IOException | RuntimeException ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to save data.yml", ex);
                return false;
            }
        }
    }

    private void writeCatalog(int next, List<SavedItem> records) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("next-id", next);
        for (SavedItem record : records) {
            String path = "items." + record.id();
            yaml.set(path + ".id", record.id());
            yaml.set(path + ".original-owner-uuid", record.originalOwner().toString());
            yaml.set(path + ".original-owner-name", record.originalName());
            yaml.set(path + ".original-timestamp", record.originalTimestamp());
            yaml.set(path + ".current-owner-uuid",
                    record.owner().uuid() == null ? "" : record.owner().uuid().toString());
            yaml.set(path + ".current-owner-name", record.owner().name());
            yaml.set(path + ".current-timestamp", record.owner().timestamp());
            yaml.set(path + ".snapshot", record.snapshot());
            yaml.set(path + ".last-name", record.lastName());
        }

        Path folder = Files.createDirectories(file.toPath().getParent());
        Path temp = Files.createTempFile(folder, "data-", ".tmp");
        try {
            yaml.save(temp.toFile());
            try {
                Files.move(temp, file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Reserves and returns the next unique tracked id. */
    public synchronized int reserveNextId() {
        if (nextId == Integer.MAX_VALUE) {
            throw new IllegalStateException("No tracked item IDs left");
        }
        return nextId++;
    }

    synchronized int nextIdForImport() {
        return nextId;
    }

    /** SQL backends refill their queue off the game thread. YAML can assign immediately. */
    public int tryReserve() { return reserveNextId(); }

    public void requestIds(UUID player, int count, Runnable ready) {}

    /** A SQL backend only writes rows whose owner or display name actually changed. */
    public synchronized void ownerChanged(TrackedItem item) { catalogVersion++; }

    /** Cache invalidation for scoreboard counts, independent of disk flushes. */
    public synchronized long catalogVersion() { return catalogVersion; }

    public void close() { save(); }

    public synchronized TrackedItem removeChecked(int id, @Nullable TrackedItem.Ownership expected) {
        TrackedItem item = get(id);
        if (item == null || (expected != null && expected != item.getOwnership())) {
            return null;
        }
        return remove(id);
    }

    /** Adds (or replaces) a record in memory. Caller is responsible for save(). */
    public synchronized void put(TrackedItem record) {
        if (record.getId() <= 0) {
            throw new IllegalArgumentException("Tracked item IDs must be positive");
        }
        nextId = Math.max(nextId, Math.incrementExact(record.getId()));
        items.put(record.getId(), record);
        catalogVersion++;
        sorted = null;
    }

    @Nullable
    public synchronized TrackedItem get(int id) {
        return items.get(id);
    }

    public synchronized boolean has(int id) {
        return items.containsKey(id);
    }

    /** Removes a single tracked record. Caller is responsible for save(). */
    @Nullable
    public synchronized TrackedItem remove(int id) {
        catalogVersion++;
        sorted = null;
        return items.remove(id);
    }

    /** Keep IDs monotonic: offline players and containers can still hold old IDs. */
    public synchronized int clearAll() {
        return drain().size();
    }

    /** Detach the entire old catalog so region tasks clean only the records reset removed. */
    public synchronized Map<Integer, TrackedItem> drain() {
        catalogVersion++;
        Map<Integer, TrackedItem> removed = items;
        items = new LinkedHashMap<>();
        sorted = null;
        return Collections.unmodifiableMap(removed);
    }

    /** All tracked items, sorted ascending by id (catalog order). */
    public synchronized List<TrackedItem> getAllSorted() {
        if (sorted == null) {
            sorted = items.values().stream().sorted(Comparator.comparingInt(TrackedItem::getId)).toList();
        }
        return sorted;
    }

    public synchronized int size() {
        return items.size();
    }
}
