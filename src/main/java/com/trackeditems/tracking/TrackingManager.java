package com.trackeditems.tracking;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.api.TrackedItemEvent;
import com.trackeditems.api.TrackedItemEvent.Cause;
import com.trackeditems.integration.CatalogService;
import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.SqlDataManager;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.util.ColorUtil;
import com.trackeditems.util.ItemKeys;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The heart of the plugin: assigns tracked numbers to template items the moment
 * a (non-admin) player obtains them, keeps ownership records up to date, runs the
 * periodic safety-net scan, and handles the death-drop broadcast.
 *
 * Ownership is detected from several angles (pickups, clicks, drags, join, and
 * the periodic scan) — all of which funnel into {@link #processPlayer(Player)},
 * so the logic lives in exactly one place.
 */
public class TrackingManager {

    private final TrackedItemsPlugin plugin;
    private final PluginConfig config;
    private final DataManager data;
    private final ItemKeys keys;
    private final Set<UUID> pendingScans = ConcurrentHashMap.newKeySet();
    private Consumer<TrackedItemEvent> events = ignored -> {};

    public void onChange(Consumer<TrackedItemEvent> events) {
        this.events = events;
    }

    @Nullable
    private Runnable scanTask;

    public TrackingManager(TrackedItemsPlugin plugin, PluginConfig config,
                           DataManager data, ItemKeys keys) {
        this.plugin = plugin;
        this.config = config;
        this.data = data;
        this.keys = keys;
    }

    // ------------------------------------------------------------------
    //  Periodic scan
    // ------------------------------------------------------------------

    /** Starts (or restarts) the repeating inventory scan using the configured interval. */
    public synchronized void startScanTask() {
        stopScanTask();
        long ticks = Math.max(20L, config.getScanIntervalSeconds() * 20L);
        this.scanTask = plugin.getTasks().repeat(
                () -> plugin.getTasks().forEachPlayer(this::processPlayer), ticks, ticks);
    }

    public synchronized void stopScanTask() {
        if (scanTask != null) {
            scanTask.run();
            scanTask = null;
        }
    }

    /** Schedules a one-tick-later scan of a single player (used by events). */
    public void scheduleProcess(Player player) {
        UUID id = player.getUniqueId();
        if (!pendingScans.add(id)) {
            return;
        }
        if (!plugin.isEnabled()) {
            pendingScans.remove(id);
            return;
        }
        plugin.getTasks().nextTick(player, () -> {
            pendingScans.remove(id);
            processPlayer(player);
        }, () -> pendingScans.remove(id));
    }

    // ------------------------------------------------------------------
    //  Core processing
    // ------------------------------------------------------------------

    /**
     * Scans a player's inventory: assigns numbers to unassigned template items
     * and refreshes ownership for already-tracked items.
     */
    public void processPlayer(Player player) {
        if (player == null) {
            return;
        }
        if ((config.isIgnoreAdmins() && player.hasPermission("trackeditems.admin")) || config.isExcluded(player)) {
            return;
        }

        boolean changed = false;
        boolean numbered = false;
        int awaitingIds = 0;
        List<TrackedItemEvent> updates = new ArrayList<>();
        PlayerInventory inv = player.getInventory();
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null) {
                continue;
            }
            int id = keys.inspect(item);
            if (id > 0) {
                changed |= updateOwnership(player.getUniqueId(), player.getName(), id, updates);
            } else if (id == ItemKeys.TEMPLATE && item.getAmount() == 1) {
                // A stack would copy the same ID onto both halves when split.
                int number = data.tryReserve();
                if (number < 1) {
                    awaitingIds++;
                    continue;
                }
                ItemStack assigned = assignNew(player, item, number, updates);
                if (assigned != null) {
                    inv.setItem(i, assigned);
                    numbered = true;
                    changed = true;
                }
            }
        }

        if (changed) {
            data.requestSave();
        }
        if (awaitingIds > 0) {
            data.requestIds(player.getUniqueId(), awaitingIds, () -> scheduleProcess(player));
        }
        if (numbered) {
            config.playSound(player, "assigned");
        }
        updates.forEach(events);
    }

    /**
     * Turns a template item into a tracked item: reserves a unique number, snapshots
     * the original for the GUI, records ownership, and prefixes the real item's name.
     *
     * @return the new (prefixed) item to place back in the slot, or {@code null} on failure
     */
    @Nullable
    private ItemStack assignNew(Player player, ItemStack templateItem, int id, List<TrackedItemEvent> updates) {
        // Snapshot of the original (before the prefix) for GUI display.
        ItemStack snapshot = templateItem.clone();
        snapshot.setAmount(1);
        ItemMeta snapMeta = snapshot.getItemMeta();
        if (snapMeta != null) {
            keys.clearAll(snapMeta);
            snapshot.setItemMeta(snapMeta);
        }
        String originalName = ColorUtil.text().name(templateItem);

        ItemStack result = templateItem.clone();
        ItemMeta meta = result.getItemMeta();
        if (meta == null) {
            return null;
        }

        String encoded = TrackedItem.encodeSnapshot(snapshot);
        UUID owner = player.getUniqueId();
        String name = player.getName();
        long now = System.currentTimeMillis();
        keys.setId(meta, id);
        ColorUtil.text().prefix(result, meta, config.numberPrefix(id));
        if (!result.setItemMeta(meta)) {
            return null;
        }
        TrackedItem record = new TrackedItem(id, owner, name, now, owner, name, now, encoded, originalName);
        data.put(record);
        updates.add(new TrackedItemEvent(Cause.ASSIGNED, CatalogService.snapshot(record), name));

        plugin.getLogger().info("Assigned tracked item #" + id + " to "
                + player.getName() + " (" + originalName + ").");
        return result;
    }

    /**
     * Refreshes the current owner of an already-tracked item to the given player.
     *
     * @return true if the record changed (and needs saving)
     */
    private boolean updateOwnership(UUID owner, String name, int id, List<TrackedItemEvent> updates) {
        synchronized (data) {
            TrackedItem record = data.get(id);
            if (record == null) {
                return false; // Never recreate retired IDs from stale copies.
            }
            boolean changed = false;
            boolean transfer = !owner.equals(record.getCurrentOwner());
            if (transfer) {
                record.setCurrentOwner(owner, name);
                changed = true;
            } else if (!name.equals(record.getCurrentOwnerName())) {
                record.setCurrentOwnerName(name);
                changed = true;
            }
            if (owner.equals(record.getOriginalOwner()) && !name.equals(record.getOriginalOwnerName())) {
                record.setOriginalOwnerName(name);
                changed = true;
            }
            if (transfer) {
                updates.add(new TrackedItemEvent(Cause.TRANSFERRED, CatalogService.snapshot(record), name));
            }
            if (changed) {
                data.ownerChanged(record);
            }
            return changed;
        }
    }

    // ------------------------------------------------------------------
    //  Death / drop
    // ------------------------------------------------------------------

    /** Handles a death: broadcasts for any tracked item that actually drops. */
    public void handleDeath(PlayerDeathEvent event) {
        handleDeath(event, null);
    }

    void handleDeath(PlayerDeathEvent event, @Nullable String playerName) {
        List<ItemStack> drops = event.getDrops();
        // Paper also makes deaths cancellable. The listener ignores cancelled events.
        if (event.getKeepInventory() || drops.isEmpty()) {
            return;
        }

        Set<Integer> excluded = new HashSet<>();
        for (ItemStack kept : plugin.getPlatform().keptItems(event)) {
            excluded.add(keys.getId(kept));
        }
        String announcement = config.getDeathBroadcast();
        List<TrackedItemEvent> updates = new ArrayList<>();
        boolean changed = false;
        for (ItemStack drop : drops) {
            Integer id = keys.getId(drop);
            if (id == null || !excluded.add(id)) {
                continue;
            }
            synchronized (data) {
                TrackedItem record = data.get(id);
                if (record == null) {
                    continue;
                }
                if (record.hasCurrentOwner()) {
                    String name = playerName == null ? record.getCurrentOwnerName() : playerName;
                    record.clearCurrentOwner();
                    data.ownerChanged(record);
                    updates.add(new TrackedItemEvent(Cause.DEATH, CatalogService.snapshot(record), name));
                    changed = true;
                }
            }
            if (announcement != null) {
                broadcastDeathDrop(event.getEntity(), drop, announcement);
            }
        }

        if (changed) {
            data.requestSave();
        }
        updates.forEach(events);
    }

    private void broadcastDeathDrop(Player player, ItemStack item, String fmt) {
        String playerName = player.getName();

        if (plugin.getTasks().isFolia()) {
            var message = ColorUtil.text().death(fmt, playerName, item);
            plugin.getTasks().forEachPlayer(message::accept);
            message.accept(Bukkit.getConsoleSender());
        } else {
            ColorUtil.text().broadcastDeath(fmt, playerName, item);
        }
    }

    /** Called when a tracked item is dropped by a player (no longer owned). */
    public void handleManualDrop(ItemStack item) {
        handleManualDrop(item, null);
    }

    void handleManualDrop(ItemStack item, @Nullable String playerName) {
        TrackedItemEvent update;
        Integer id = keys.getId(item);
        if (id == null) {
            return;
        }
        synchronized (data) {
            TrackedItem record = data.get(id);
            if (record == null || !record.hasCurrentOwner()) {
                return;
            }
            String name = playerName == null ? record.getCurrentOwnerName() : playerName;
            record.clearCurrentOwner();
            data.ownerChanged(record);
            update = new TrackedItemEvent(Cause.DROPPED, CatalogService.snapshot(record), name);
        }
        data.requestSave();
        events.accept(update);
    }

    // ------------------------------------------------------------------
    //  Admin removal (/ti remove, /ti reset)
    // ------------------------------------------------------------------

    /**
     * Removes a single tracked item from the catalog and, if the physical item is
     * in any online player's inventory, strips its tags and restores its name.
     *
     * @return the removed record, or {@code null} if no such id existed
     */
    @Nullable
    public TrackedItem removeTracked(int id) {
        return removeTracked(id, null);
    }

    /** A transfer on another region must invalidate an admin's previous owner check. */
    @Nullable
    public TrackedItem removeTracked(int id, @Nullable TrackedItem.Ownership expectedOwner) {
        TrackedItem record = data.removeChecked(id, expectedOwner);
        if (record == null) {
            return null;
        }
        afterRemoval(Map.of(id, record));
        return record;
    }

    /**
     * Removes every tracked item from the catalog, cleaning any physical items held
     * by online players. IDs must not be reused while old items can still exist.
     *
     * @return how many records were removed
     */
    public int resetAll() {
        Map<Integer, TrackedItem> removed = data.drain();
        afterRemoval(removed);
        return removed.size();
    }

    private void afterRemoval(Map<Integer, TrackedItem> removed) {
        if (data instanceof SqlDataManager) {
            // JDBC has already committed the deletion. Return to Bukkit for inventory work.
            if (plugin.isEnabled()) {
                plugin.getTasks().later(() -> cleanOnlineItems(removed));
            }
        } else {
            data.save();
            cleanOnlineItems(removed);
        }
    }

    /** Decode snapshots only for items actually held, including those on cursors. */
    public void cleanOnlineItems(Map<Integer, TrackedItem> removed) {
        if (removed.isEmpty()) {
            return;
        }
        plugin.getTasks().forEachPlayer(player -> {
            PlayerInventory inventory = player.getInventory();
            ItemStack[] contents = inventory.getContents();
            for (int i = 0; i < contents.length; i++) {
                if (cleanIfTracked(contents[i], removed)) {
                    inventory.setItem(i, contents[i]);
                }
            }
            ItemStack cursor = player.getItemOnCursor();
            if (cleanIfTracked(cursor, removed)) {
                player.setItemOnCursor(cursor);
            }
        });
    }

    private boolean cleanIfTracked(ItemStack item, Map<Integer, TrackedItem> removed) {
        Integer id = keys.getId(item);
        TrackedItem record = id == null ? null : removed.get(id);
        return record != null && unmarkItem(item, id, record);
    }

    /** Strip only our own tags and restore the original name, leaving other metadata intact. */
    public boolean unmarkItem(ItemStack item) {
        Integer id = keys.getId(item);
        return unmarkItem(item, id, id == null ? null : data.get(id));
    }

    private boolean unmarkItem(ItemStack item, @Nullable Integer id, @Nullable TrackedItem record) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !keys.isManaged(item)) {
            return false;
        }
        keys.clearAll(meta);
        if (id != null) {
            ColorUtil.text().restore(meta, id, record == null ? null : record.toSnapshotItem());
        }
        return item.setItemMeta(meta);
    }
}
