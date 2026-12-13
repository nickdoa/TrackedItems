package com.trackeditems.tracking;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.util.ColorUtil;
import com.trackeditems.util.ItemKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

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
    private final Set<UUID> pendingScans = new HashSet<>();

    @Nullable
    private BukkitTask scanTask;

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
    public void startScanTask() {
        stopScanTask();
        long ticks = Math.max(20L, config.getScanIntervalSeconds() * 20L);
        this.scanTask = Bukkit.getScheduler().runTaskTimer(plugin, this::scanAll, ticks, ticks);
    }

    public void stopScanTask() {
        if (scanTask != null) {
            scanTask.cancel();
            scanTask = null;
        }
    }

    private void scanAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            processPlayer(player);
        }
    }

    /** Schedules a one-tick-later scan of a single player (used by events). */
    public void scheduleProcess(Player player) {
        UUID id = player.getUniqueId();
        if (!plugin.isEnabled() || !pendingScans.add(id)) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            pendingScans.remove(id);
            Player online = Bukkit.getPlayer(id);
            if (online != null) {
                processPlayer(online);
            }
        });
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
        if (config.isIgnoreAdmins() && player.hasPermission("trackeditems.admin")) {
            return;
        }

        boolean changed = false;
        PlayerInventory inv = player.getInventory();
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null) {
                continue;
            }
            Integer id = keys.getId(item);
            if (id != null) {
                changed |= updateOwnership(player, id);
            } else if (item.getAmount() == 1 && keys.isTemplate(item)) {
                // A stack would copy the same ID onto both halves when split.
                ItemStack assigned = assignNew(player, item);
                if (assigned != null) {
                    inv.setItem(i, assigned);
                    changed = true;
                }
            }
        }

        if (changed) {
            data.requestSave();
        }
    }

    /**
     * Turns a template item into a tracked item: reserves a unique number, snapshots
     * the original for the GUI, records ownership, and prefixes the real item's name.
     *
     * @return the new (prefixed) item to place back in the slot, or {@code null} on failure
     */
    @Nullable
    private ItemStack assignNew(Player player, ItemStack templateItem) {
        // Snapshot of the original (before the prefix) for GUI display.
        ItemStack snapshot = templateItem.clone();
        snapshot.setAmount(1);
        ItemMeta snapMeta = snapshot.getItemMeta();
        if (snapMeta != null) {
            keys.clearAll(snapMeta);
            snapshot.setItemMeta(snapMeta);
        }
        String originalName = ColorUtil.toLegacy(templateItem.effectiveName());

        ItemStack result = templateItem.clone();
        ItemMeta meta = result.getItemMeta();
        if (meta == null) {
            return null;
        }

        int id = data.reserveNextId();

        keys.setId(meta, id);

        Component base = meta.hasDisplayName() ? meta.displayName() : result.effectiveName();
        Component prefix = ColorUtil.legacy("&6&l[#" + id + "] ");
        meta.displayName(Component.empty().decoration(TextDecoration.ITALIC, false)
                .append(prefix).append(base));
        result.setItemMeta(meta);

        long now = System.currentTimeMillis();
        TrackedItem record = new TrackedItem(
                id,
                player.getUniqueId(), player.getName(), now,
                player.getUniqueId(), player.getName(), now,
                TrackedItem.encodeSnapshot(snapshot),
                originalName);
        data.put(record);

        plugin.getLogger().info("Assigned tracked item #" + id + " to "
                + player.getName() + " (" + originalName + ").");
        return result;
    }

    /**
     * Refreshes the current owner of an already-tracked item to the given player.
     *
     * @return true if the record changed (and needs saving)
     */
    private boolean updateOwnership(Player player, int id) {
        TrackedItem record = data.get(id);
        if (record == null) {
            // The item carries an id we no longer track (removed via /ti remove or
            // cleared via /ti reset). Leave it alone; it just won't show in the catalog.
            return false;
        }

        boolean changed = false;

        if (!player.getUniqueId().equals(record.getCurrentOwner())) {
            record.setCurrentOwner(player.getUniqueId(), player.getName());
            changed = true;
        } else if (!player.getName().equals(record.getCurrentOwnerName())) {
            record.setCurrentOwnerName(player.getName());
            changed = true;
        }

        // Keep the original owner's display name fresh if this is them.
        if (player.getUniqueId().equals(record.getOriginalOwner())
                && !player.getName().equals(record.getOriginalOwnerName())) {
            record.setOriginalOwnerName(player.getName());
            changed = true;
        }

        return changed;
    }

    // ------------------------------------------------------------------
    //  Death / drop
    // ------------------------------------------------------------------

    /** Handles a death: broadcasts for any tracked item that actually drops. */
    public void handleDeath(PlayerDeathEvent event) {
        List<ItemStack> drops = event.getDrops();
        if (event.isCancelled() || event.getKeepInventory() || drops.isEmpty()) {
            return;
        }

        Set<Integer> excluded = new HashSet<>();
        for (ItemStack kept : event.getItemsToKeep()) {
            excluded.add(keys.getId(kept));
        }
        boolean changed = false;
        for (ItemStack drop : drops) {
            Integer id = keys.getId(drop);
            if (id == null || !excluded.add(id)) {
                continue;
            }
            TrackedItem record = data.get(id);
            if (record == null) {
                continue;
            }
            broadcastDeathDrop(event.getEntity(), drop);
            if (record.hasCurrentOwner()) {
                record.clearCurrentOwner();
                changed = true;
            }
        }

        if (changed) {
            data.requestSave();
        }
    }

    private void broadcastDeathDrop(Player player, ItemStack item) {
        String fmt = config.getDeathBroadcast();
        String playerName = player.getName();

        // The item's name already includes the "[#id] " prefix; make it hoverable.
        Component itemName = item.effectiveName().hoverEvent(item.asHoverEvent());

        Component message;
        int idx = fmt.indexOf("{item}");
        if (idx < 0) {
            message = ColorUtil.legacy(fmt.replace("{player}", playerName))
                    .append(Component.space())
                    .append(itemName);
        } else {
            String before = fmt.substring(0, idx).replace("{player}", playerName);
            String after = fmt.substring(idx + "{item}".length()).replace("{player}", playerName);
            message = ColorUtil.legacy(before).append(itemName).append(ColorUtil.legacy(after));
        }

        Bukkit.broadcast(Component.empty());
        Bukkit.broadcast(message);
        Bukkit.broadcast(Component.empty());
    }

    /** Called when a tracked item is dropped by a player (no longer owned). */
    public void handleManualDrop(ItemStack item) {
        Integer id = keys.getId(item);
        if (id == null) {
            return;
        }
        TrackedItem record = data.get(id);
        if (record != null && record.hasCurrentOwner()) {
            record.clearCurrentOwner();
            data.requestSave();
        }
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
        TrackedItem record = data.get(id);
        if (record == null) {
            return null;
        }
        cleanOnlineItems(id);
        data.remove(id);
        data.save();
        return record;
    }

    /**
     * Removes every tracked item from the catalog, cleaning any physical items held
     * by online players. IDs must not be reused while old items can still exist.
     *
     * @return how many records were removed
     */
    public int resetAll() {
        cleanOnlineItems(null);
        int removed = data.clearAll();
        data.save();
        return removed;
    }

    /** Decode snapshots only for items actually held, including those on cursors. */
    private void cleanOnlineItems(@Nullable Integer targetId) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerInventory inventory = player.getInventory();
            ItemStack[] contents = inventory.getContents();
            for (int i = 0; i < contents.length; i++) {
                if (cleanIfTracked(contents[i], targetId)) {
                    inventory.setItem(i, contents[i]);
                }
            }
            ItemStack cursor = player.getItemOnCursor();
            if (cleanIfTracked(cursor, targetId)) {
                player.setItemOnCursor(cursor);
            }
        }
    }

    private boolean cleanIfTracked(ItemStack item, @Nullable Integer targetId) {
        Integer id = keys.getId(item);
        if (id == null || (targetId != null && !targetId.equals(id))) {
            return false;
        }
        return unmarkItem(item);
    }

    /** Strip only our own tags and restore the original name, leaving other metadata intact. */
    public boolean unmarkItem(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !keys.isManaged(item)) {
            return false;
        }
        Integer id = keys.getId(item);
        keys.clearAll(meta);
        if (id != null) {
            TrackedItem record = data.get(id);
            restoreName(meta, id, record == null ? null : record.toSnapshotItem());
        }
        return item.setItemMeta(meta);
    }

    /** Retired copies can come back from storage after the snapshot is gone. */
    private void restoreName(ItemMeta meta, int id, @Nullable ItemStack snapshot) {
        if (snapshot == null) {
            Component name = meta.displayName();
            if (name != null) {
                meta.displayName(name.replaceText(text -> text.match("^\\[#" + id + "\\] ")
                        .once().replacement(Component.empty())));
            }
            return;
        }
        ItemMeta original = snapshot.getItemMeta();
        meta.displayName(original == null ? null : original.displayName());
    }
}
