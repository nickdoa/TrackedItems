package com.trackeditems.gui;

import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.util.ColorUtil;
import com.trackeditems.util.ItemKeys;
import com.trackeditems.util.TimeUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds and opens the Tracked Items catalog GUI. The catalog is paginated:
 * every row except the last shows tracked items, and the last row holds the
 * navigation (previous / info book / next).
 */
public class GuiManager {

    private final Plugin plugin;
    private final PluginConfig config;
    private final DataManager data;
    private final ItemKeys keys;
    private final Map<TrackedItem, ItemStack> visibleSnapshots = new HashMap<>();

    private BukkitTask refreshTask;

    public GuiManager(Plugin plugin, PluginConfig config, DataManager data, ItemKeys keys) {
        this.plugin = plugin;
        this.config = config;
        this.data = data;
        this.keys = keys;
    }

    /**
     * Starts the once-per-second task that re-renders any open catalog menus so the
     * "time since" values tick up live while a player is hovering an item.
     */
    public void startRefreshTask() {
        stopRefreshTask();
        this.refreshTask = Bukkit.getScheduler().runTaskTimer(plugin, this::refreshOpenMenus, 20L, 20L);
    }

    public void stopRefreshTask() {
        if (refreshTask != null) {
            refreshTask.cancel();
            refreshTask = null;
        }
    }

    /** Prevent unprotected preview items from remaining open after shutdown. */
    public void closeOpenMenus() {
        for (Player player : List.copyOf(Bukkit.getOnlinePlayers())) {
            if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof TrackedItemsHolder) {
                player.closeInventory();
            }
        }
        visibleSnapshots.clear();
    }

    /** Share each rendered display across viewers, but only for this second. */
    private void refreshOpenMenus() {
        Map<TrackedItem, ItemStack> previews = new HashMap<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Inventory top = player.getOpenInventory().getTopInventory();
            if (top.getHolder(false) instanceof TrackedItemsHolder holder) {
                renderPage(holder, holder.getPage(), previews);
            }
        }
        visibleSnapshots.keySet().retainAll(previews.keySet());
    }

    /** Opens the catalog at the given (zero-based) page for the player. */
    public void open(Player player, int page) {
        int size = config.getGuiRows() * 9;
        int lastRowStart = size - 9;
        Set<Integer> used = new HashSet<>();
        int infoSlot = resolveSlot(config.getInfoItem().slot, lastRowStart + 4, lastRowStart, used);
        int nextSlot = resolveSlot(config.getNextPage().slot, infoSlot + 1, lastRowStart, used);
        int prevSlot = resolveSlot(config.getPreviousPage().slot, infoSlot - 1, lastRowStart, used);

        // The first render sets the actual page and draws both arrows.
        TrackedItemsHolder holder =
                new TrackedItemsHolder(-1, infoSlot, nextSlot, prevSlot, false, false);
        Inventory inv = Bukkit.createInventory(holder, size, config.getGuiTitle());
        holder.setInventory(inv);

        // Fill the navigation row with filler panes.
        ItemStack filler = buildSpecItem(config.getFiller());
        for (int slot = lastRowStart; slot < size; slot++) {
            inv.setItem(slot, filler);
        }

        // Info book.
        inv.setItem(infoSlot, buildSpecItem(config.getInfoItem()));

        showPage(holder, page);
        player.openInventory(inv);
    }

    void showPage(TrackedItemsHolder holder, int page) {
        renderPage(holder, page, new HashMap<>());
    }

    private void renderPage(TrackedItemsHolder holder, int page, Map<TrackedItem, ItemStack> previews) {
        Inventory inv = holder.getInventory();
        int capacity = inv.getSize() - 9;
        List<TrackedItem> all = data.getAllSorted();
        int lastPage = Math.max(0, all.size() - 1) / capacity;
        page = Math.clamp(page, 0, lastPage);
        boolean hasNext = page < lastPage;
        if (holder.getPage() != page || holder.hasNext() != hasNext) {
            holder.setPage(page, hasNext);
            placeArrow(inv, holder.getNextSlot(), hasNext, config.getNextPage());
            placeArrow(inv, holder.getPrevSlot(), holder.hasPrev(), config.getPreviousPage());
        }

        int start = page * capacity;
        for (int i = 0; i < capacity; i++) {
            int index = start + i;
            if (index < all.size()) {
                inv.setItem(i, previews.computeIfAbsent(all.get(index), this::buildTrackedDisplay));
            } else {
                inv.setItem(i, null);
            }
        }
    }

    private void placeArrow(Inventory inv, int slot, boolean available, PluginConfig.GuiItemSpec arrow) {
        inv.setItem(slot, buildSpecItem(available || !config.isHideArrowsWhenUnavailable()
                ? arrow : config.getFiller()));
    }

    /** Keep all three controls in distinct slots, wrapping within the last row. */
    private int resolveSlot(int configured, int auto, int rowStart, Set<Integer> used) {
        if (configured >= rowStart && configured < rowStart + 9 && used.add(configured)) {
            return configured;
        }
        int slot = rowStart + Math.floorMod(auto - rowStart, 9);
        while (!used.add(slot)) {
            slot = rowStart + (slot - rowStart + 1) % 9;
        }
        return slot;
    }

    /** Builds a simple decorative GUI item from a config spec. */
    private ItemStack buildSpecItem(PluginConfig.GuiItemSpec spec) {
        ItemStack item = new ItemStack(spec.material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (spec.name == null || spec.name.isBlank()) {
                meta.displayName(Component.empty());
            } else {
                meta.displayName(ColorUtil.legacy(spec.name));
            }
            if (spec.lore != null && !spec.lore.isEmpty()) {
                meta.lore(ColorUtil.legacyList(spec.lore));
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack readSnapshot(TrackedItem record) {
        ItemStack item = record.toSnapshotItem();
        if (item == null || item.isEmpty()) {
            item = new ItemStack(Material.PAPER);
            ItemMeta fallback = item.getItemMeta();
            if (fallback != null) {
                fallback.displayName(ColorUtil.legacy("&7Tracked Item #" + record.getId()));
                item.setItemMeta(fallback);
            }
        }
        item.setAmount(1);
        return item;
    }

    /** Add fresh lore only to a clone so the cached snapshot stays pristine. */
    public ItemStack buildTrackedDisplay(TrackedItem record) {
        ItemStack item = visibleSnapshots.computeIfAbsent(record, this::readSnapshot).clone();
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }

        // Strip our hidden tags so the preview item is clean.
        keys.clearAll(meta);

        // Original lore + appended tracked block.
        List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.addAll(buildTrackedLore(record));
        meta.lore(lore);

        item.setItemMeta(meta);
        return item;
    }

    /** Builds the configurable tracked-info lore block for a record. */
    private List<Component> buildTrackedLore(TrackedItem record) {
        List<Component> out = new ArrayList<>();

        String originalTime = TimeUtil.since(record.getOriginalTimestamp());
        boolean hasCurrent = record.hasCurrentOwner();
        String currentOwnerText = hasCurrent
                ? "&a" + safe(record.getCurrentOwnerName())
                : config.getTrackedLoreNoneText();
        String currentTime = hasCurrent ? TimeUtil.since(record.getCurrentTimestamp()) : "";

        for (String line : config.getTrackedLoreLines()) {
            // When there is no current owner, omit the "time since current owner" line.
            if (!hasCurrent && line.contains("{current_time}")) {
                continue;
            }
            String resolved = line
                    .replace("{id}", String.valueOf(record.getId()))
                    .replace("{original_owner}", safe(record.getOriginalOwnerName()))
                    .replace("{original_time}", originalTime)
                    .replace("{current_owner}", currentOwnerText)
                    .replace("{current_time}", currentTime);
            out.add(ColorUtil.legacy(resolved));
        }
        return out;
    }

    private String safe(String s) {
        return s == null ? "Unknown" : s;
    }
}
