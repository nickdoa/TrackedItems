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

import java.util.List;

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
        Bukkit.getScheduler().runTask(plugin, () -> processPlayer(player));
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
            if (keys.hasId(item)) {
                changed |= updateOwnership(player, item);
            } else if (keys.isTemplate(item)) {
                ItemStack assigned = assignNew(player, item);
                if (assigned != null) {
                    inv.setItem(i, assigned);
                    changed = true;
                }
            }
        }

        if (changed) {
            data.save();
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
        meta.displayName(prefix.append(base).decoration(TextDecoration.ITALIC, false));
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
    private boolean updateOwnership(Player player, ItemStack item) {
        Integer id = keys.getId(item);
        if (id == null) {
            return false;
        }

        TrackedItem record = data.get(id);
        long now = System.currentTimeMillis();

        if (record == null) {
            // The item carries an id but we have no record (e.g. data loss). Rebuild it.
            ItemStack snapshot = item.clone();
            snapshot.setAmount(1);
            ItemMeta sm = snapshot.getItemMeta();
            if (sm != null) {
                keys.clearAll(sm);
                snapshot.setItemMeta(sm);
            }
            String name = ColorUtil.toLegacy(item.effectiveName());
            record = new TrackedItem(id,
                    player.getUniqueId(), player.getName(), now,
                    player.getUniqueId(), player.getName(), now,
                    TrackedItem.encodeSnapshot(snapshot), name);
            data.put(record);
            return true;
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
        if (drops.isEmpty()) {
            return; // keepInventory or everything kept -> nothing dropped, no broadcast
        }

        boolean changed = false;
        for (ItemStack drop : drops) {
            if (!keys.hasId(drop)) {
                continue;
            }
            broadcastDeathDrop(event.getEntity(), drop);

            Integer id = keys.getId(drop);
            TrackedItem record = id == null ? null : data.get(id);
            if (record != null && record.hasCurrentOwner()) {
                record.clearCurrentOwner();
                changed = true;
            }
        }

        if (changed) {
            data.save();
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
        if (!keys.hasId(item)) {
            return;
        }
        Integer id = keys.getId(item);
        if (id == null) {
            return;
        }
        TrackedItem record = data.get(id);
        if (record != null && record.hasCurrentOwner()) {
            record.clearCurrentOwner();
            data.save();
        }
    }
}
