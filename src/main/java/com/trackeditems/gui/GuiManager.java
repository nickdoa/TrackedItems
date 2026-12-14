package com.trackeditems.gui;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.util.ColorUtil;
import com.trackeditems.util.ItemKeys;
import com.trackeditems.util.TimeUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.Nullable;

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

    private final TrackedItemsPlugin plugin;
    private final PluginConfig config;
    private final DataManager data;
    private final ItemKeys keys;

    private Runnable cancelRefresh;

    public GuiManager(TrackedItemsPlugin plugin, PluginConfig config, DataManager data, ItemKeys keys) {
        this.plugin = plugin;
        this.config = config;
        this.data = data;
        this.keys = keys;
    }

    /** Restart the live menu timer with the current interval. */
    public synchronized void startRefreshTask() {
        stopRefreshTask();
        long ticks = config.gui().refreshIntervalSeconds() * 20L;
        cancelRefresh = plugin.getTasks().repeat(this::refreshOpenMenus, ticks, ticks);
    }

    public synchronized void stopRefreshTask() {
        if (cancelRefresh != null) {
            cancelRefresh.run();
            cancelRefresh = null;
        }
    }

    /** Prevent unprotected preview items from remaining open after shutdown. */
    public void closeOpenMenus() {
        plugin.getTasks().forEachPlayer(player -> {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof TrackedItemsHolder) {
                player.closeInventory();
            }
        });
    }

    /** Share rendered displays only on servers with a single game thread. */
    private void refreshOpenMenus() {
        Map<TrackedItem, ItemStack> previews = plugin.getTasks().isFolia() ? null : new HashMap<>();
        plugin.getTasks().forEachPlayer(player -> {
            Inventory top = player.getOpenInventory().getTopInventory();
            if (top.getHolder() instanceof TrackedItemsHolder holder) {
                renderPage(holder, holder.getPage(), previews);
            }
        });
    }

    /** Opens the catalog at the given (zero-based) page for the player. */
    public void open(Player player, int page) {
        plugin.getTasks().runFor(player, () -> openOwned(player, page));
    }

    private void openOwned(Player player, int page) {
        PluginConfig.GuiSettings settings = config.gui();
        int size = settings.rows() * 9;
        int lastRowStart = size - 9;
        NavigationSlots slots = NavigationSlots.resolve(lastRowStart, settings.infoItem().slot,
                settings.nextPage().slot, settings.previousPage().slot);

        // The first render sets the actual page and draws both arrows.
        TrackedItemsHolder holder = new TrackedItemsHolder(settings, slots.info(), slots.next(), slots.previous());
        Inventory inv = Bukkit.createInventory(holder, size, settings.title());
        holder.setInventory(inv);

        // Fill the navigation row with filler panes.
        ItemStack filler = buildSpecItem(settings.filler());
        for (int slot = lastRowStart; slot < size; slot++) {
            inv.setItem(slot, filler);
        }

        // Info book.
        inv.setItem(slots.info(), buildSpecItem(settings.infoItem()));

        showPage(holder, page);
        player.openInventory(inv);
    }

    void showPage(TrackedItemsHolder holder, int page) {
        renderPage(holder, page, null);
    }

    private void renderPage(TrackedItemsHolder holder, int page, @Nullable Map<TrackedItem, ItemStack> previews) {
        Inventory inv = holder.getInventory();
        int capacity = inv.getSize() - 9;
        List<TrackedItem> all = data.getAllSorted();
        int lastPage = Math.max(0, all.size() - 1) / capacity;
        page = Math.clamp(page, 0, lastPage);
        boolean hasNext = page < lastPage;
        if (holder.getPage() != page || holder.hasNext() != hasNext) {
            holder.setPage(page, hasNext);
            placeArrow(holder, holder.getNextSlot(), hasNext, holder.settings.nextPage());
            placeArrow(holder, holder.getPrevSlot(), holder.hasPrev(), holder.settings.previousPage());
        }

        int start = page * capacity;
        holder.snapshots.keySet().retainAll(all.subList(start, Math.min(start + capacity, all.size())));
        for (int i = 0; i < capacity; i++) {
            int index = start + i;
            if (index < all.size()) {
                TrackedItem record = all.get(index);
                ItemStack display = previews == null ? buildTrackedDisplay(holder, record)
                        : previews.computeIfAbsent(record, entry -> buildTrackedDisplay(holder, entry));
                inv.setItem(i, display);
            } else {
                inv.setItem(i, null);
            }
        }
    }

    private void placeArrow(TrackedItemsHolder holder, int slot, boolean available, PluginConfig.GuiItemSpec arrow) {
        holder.getInventory().setItem(slot, buildSpecItem(available || !holder.settings.hideArrowsWhenUnavailable()
                ? arrow : holder.settings.filler()));
    }

    record NavigationSlots(int info, int next, int previous) {
        static NavigationSlots resolve(int rowStart, int info, int next, int previous) {
            // Reserve explicit choices before placing automatic controls. First choice wins ties.
            Set<Integer> used = new HashSet<>();
            info = reserve(info, rowStart, used);
            next = reserve(next, rowStart, used);
            previous = reserve(previous, rowStart, used);

            if (info == -1) {
                info = available(rowStart + 4, rowStart, used);
            }
            if (next == -1) {
                next = available(info + 1, rowStart, used);
            }
            if (previous == -1) {
                previous = available(info - 1, rowStart, used);
            }
            return new NavigationSlots(info, next, previous);
        }

        private static int reserve(int slot, int rowStart, Set<Integer> used) {
            return slot >= rowStart && slot < rowStart + 9 && used.add(slot) ? slot : -1;
        }

        private static int available(int preferred, int rowStart, Set<Integer> used) {
            int slot = rowStart + Math.floorMod(preferred - rowStart, 9);
            while (!used.add(slot)) {
                slot = rowStart + (slot - rowStart + 1) % 9;
            }
            return slot;
        }
    }

    /** Builds a simple decorative GUI item from a config spec. */
    private ItemStack buildSpecItem(PluginConfig.GuiItemSpec spec) {
        ItemStack item = new ItemStack(spec.material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            ColorUtil.text().displayName(meta, spec.name == null || spec.name.isBlank() ? "" : spec.name);
            ColorUtil.text().appendLore(meta, spec.lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack readSnapshot(TrackedItem record) {
        ItemStack item = record.toSnapshotItem();
        if (item == null || item.getType().isAir() || item.getAmount() <= 0) {
            item = new ItemStack(Material.PAPER);
            ItemMeta fallback = item.getItemMeta();
            if (fallback != null) {
                ColorUtil.text().displayName(fallback, "&7Tracked Item #" + record.getId());
                item.setItemMeta(fallback);
            }
        }
        item.setAmount(1);
        return item;
    }

    /** Add fresh lore only to a clone so the cached snapshot stays pristine. */
    private ItemStack buildTrackedDisplay(TrackedItemsHolder holder, TrackedItem record) {
        ItemStack item = holder.snapshots.computeIfAbsent(record, this::readSnapshot).clone();
        return decorate(item, holder.settings, record);
    }

    /** Build a standalone preview without retaining it in a player's menu. */
    public ItemStack buildTrackedDisplay(TrackedItem record) {
        return decorate(readSnapshot(record), config.gui(), record);
    }

    private ItemStack decorate(ItemStack item, PluginConfig.GuiSettings settings, TrackedItem record) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }

        // Strip our hidden tags so the preview item is clean.
        keys.clearAll(meta);

        // Original lore + appended tracked block.
        ColorUtil.text().appendLore(meta, buildTrackedLore(settings, record));

        item.setItemMeta(meta);
        return item;
    }

    /** Builds the configurable tracked-info lore block for a record. */
    private List<String> buildTrackedLore(PluginConfig.GuiSettings settings, TrackedItem record) {
        List<String> out = new ArrayList<>();

        String originalTime = TimeUtil.since(record.getOriginalTimestamp());
        TrackedItem.Ownership owner = record.getOwnership();
        boolean hasCurrent = owner.uuid() != null;
        String currentOwnerText = hasCurrent
                ? settings.ownerFormat().replace("{player}", safe(owner.name()))
                : settings.noneText();
        String currentTime = hasCurrent ? TimeUtil.since(owner.timestamp()) : "";

        for (String line : settings.loreLines()) {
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
            out.add(resolved);
        }
        return out;
    }

    private String safe(String s) {
        return s == null ? "Unknown" : s;
    }
}
