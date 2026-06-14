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

import java.util.ArrayList;
import java.util.List;

/**
 * Builds and opens the Tracked Items catalog GUI. The catalog is paginated:
 * every row except the last shows tracked items, and the last row holds the
 * navigation (previous / info book / next).
 */
public class GuiManager {

    private final PluginConfig config;
    private final DataManager data;
    private final ItemKeys keys;

    public GuiManager(PluginConfig config, DataManager data, ItemKeys keys) {
        this.config = config;
        this.data = data;
        this.keys = keys;
    }

    /** Opens the catalog at the given (zero-based) page for the player. */
    public void open(Player player, int page) {
        int rows = config.getGuiRows();
        int size = rows * 9;
        int lastRowStart = size - 9;
        int capacity = lastRowStart; // content slots are everything above the last row

        List<TrackedItem> all = data.getAllSorted();
        int total = all.size();
        int totalPages = Math.max(1, (int) Math.ceil(total / (double) Math.max(1, capacity)));

        if (page < 0) {
            page = 0;
        }
        if (page >= totalPages) {
            page = totalPages - 1;
        }

        boolean hasPrev = page > 0;
        boolean hasNext = (page + 1) * capacity < total;

        int infoSlot = resolveSlot(config.getInfoItem().slot, lastRowStart + 4, size);
        int nextSlot = resolveSlot(config.getNextPage().slot, infoSlot + 1, size);
        int prevSlot = resolveSlot(config.getPreviousPage().slot, infoSlot - 1, size);

        TrackedItemsHolder holder =
                new TrackedItemsHolder(page, infoSlot, nextSlot, prevSlot, hasNext, hasPrev);
        Inventory inv = Bukkit.createInventory(holder, size, config.getGuiTitle());
        holder.setInventory(inv);

        // Fill the navigation row with filler panes.
        ItemStack filler = buildSpecItem(config.getFiller());
        for (int slot = lastRowStart; slot < size; slot++) {
            inv.setItem(slot, filler);
        }

        // Info book.
        inv.setItem(infoSlot, buildSpecItem(config.getInfoItem()));

        // Navigation arrows.
        placeArrow(inv, nextSlot, hasNext, buildSpecItem(config.getNextPage()), filler);
        placeArrow(inv, prevSlot, hasPrev, buildSpecItem(config.getPreviousPage()), filler);

        // Content for this page.
        int start = page * capacity;
        for (int i = 0; i < capacity; i++) {
            int index = start + i;
            if (index >= total) {
                break;
            }
            inv.setItem(i, buildTrackedDisplay(all.get(index)));
        }

        player.openInventory(inv);
    }

    private void placeArrow(Inventory inv, int slot, boolean available, ItemStack arrow, ItemStack filler) {
        if (available) {
            inv.setItem(slot, arrow);
        } else if (config.isHideArrowsWhenUnavailable()) {
            inv.setItem(slot, filler);
        } else {
            inv.setItem(slot, arrow);
        }
    }

    private int resolveSlot(int configured, int auto, int size) {
        int slot = configured < 0 ? auto : configured;
        if (slot < 0) {
            slot = 0;
        }
        if (slot >= size) {
            slot = size - 1;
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

    /**
     * Builds the GUI display item for a tracked record: the original item's name
     * and lore (from the snapshot) with the tracked-info block appended. The real
     * item in player inventories is never modified by this.
     */
    public ItemStack buildTrackedDisplay(TrackedItem record) {
        ItemStack item = record.toSnapshotItem();
        if (item == null) {
            item = new ItemStack(Material.PAPER);
            ItemMeta fallback = item.getItemMeta();
            if (fallback != null) {
                fallback.displayName(ColorUtil.legacy("&7Tracked Item #" + record.getId()));
                item.setItemMeta(fallback);
            }
        }
        item.setAmount(1);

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
                ? "&a" + record.getCurrentOwnerName()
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
