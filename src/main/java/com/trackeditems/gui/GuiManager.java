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
import java.util.List;
import java.util.Map;

/** Builds and opens the paginated Tracked Items catalog. */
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
        TrackedItemsHolder holder = new TrackedItemsHolder(settings);
        Inventory inv = Bukkit.createInventory(holder, settings.rows() * 9, settings.title());
        holder.setInventory(inv);
        showPage(holder, page);
        if (player.openInventory(inv) != null) {
            config.playSound(player, "open");
        }
    }

    void showPage(TrackedItemsHolder holder, int page) {
        renderPage(holder, page, null);
    }

    private void renderPage(TrackedItemsHolder holder, int requested, @Nullable Map<TrackedItem, ItemStack> previews) {
        Inventory inv = holder.getInventory();
        CatalogLayout layout = holder.settings.layout();
        List<TrackedItem> all = data.getAllSorted();
        CatalogLayout.Page page = layout.page(requested, all.size());
        if (holder.updatePage(page)) {
            renderControls(holder, page);
        }

        int start = page.index() * layout.capacity();
        List<TrackedItem> visible = all.subList(start, start + Math.min(layout.capacity(), all.size() - start));
        holder.snapshots.keySet().retainAll(visible);
        for (int i = 0; i < layout.capacity(); i++) {
            int slot = layout.itemSlots().get(i);
            if (i < visible.size()) {
                TrackedItem record = visible.get(i);
                ItemStack display = previews == null ? buildTrackedDisplay(holder, record)
                        : previews.computeIfAbsent(record, entry -> buildTrackedDisplay(holder, entry));
                inv.setItem(slot, display);
            } else {
                inv.setItem(slot, null);
            }
        }
    }

    private void renderControls(TrackedItemsHolder holder, CatalogLayout.Page page) {
        Inventory inv = holder.getInventory();
        PluginConfig.GuiSettings settings = holder.settings;
        CatalogLayout layout = settings.layout();
        ItemStack filler = buildSpecItem(settings.filler(), page);
        for (int slot : layout.fillerSlots()) {
            inv.setItem(slot, filler);
        }
        for (PluginConfig.GuiItemSpec spec : settings.decorations()) {
            ItemStack decoration = buildSpecItem(spec, page);
            for (int slot : spec.slots) {
                inv.setItem(slot, decoration);
            }
        }

        boolean showDisabled = !settings.hideArrowsWhenUnavailable();
        inv.setItem(layout.info(), buildSpecItem(settings.infoItem(), page));
        inv.setItem(layout.next(), holder.hasNext() || showDisabled
                ? buildSpecItem(settings.nextPage(), page) : filler);
        inv.setItem(layout.previous(), holder.hasPrev() || showDisabled
                ? buildSpecItem(settings.previousPage(), page) : filler);
    }

    @Nullable
    private ItemStack buildSpecItem(PluginConfig.GuiItemSpec spec, CatalogLayout.Page page) {
        if (spec.material.isAir()) {
            return null;
        }
        ItemStack item = new ItemStack(spec.material, spec.amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (spec.customModelData != null) {
                meta.setCustomModelData(spec.customModelData);
            }
            if (spec.glow != null) {
                meta.setEnchantmentGlintOverride(spec.glow);
            }
            String name = spec.name == null || spec.name.isBlank() ? "" : page.format(spec.name);
            ColorUtil.text().displayName(meta, name);
            ColorUtil.text().appendLore(meta, spec.lore.stream().map(page::format).toList());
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
