package com.trackeditems.gui;

import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.TrackedItem;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;

/**
 * Marker {@link InventoryHolder} that identifies a Tracked Items catalog GUI and
 * carries the state the click listener needs (current page, computed navigation
 * slots, and which arrows are usable on this page).
 */
public class TrackedItemsHolder implements InventoryHolder {

    // Only the viewer's thread touches this inventory and its decoded item cache.
    final Map<TrackedItem, ItemStack> snapshots = new HashMap<>();
    final PluginConfig.GuiSettings settings;
    private CatalogLayout.Page page;

    private Inventory inventory;

    public TrackedItemsHolder(PluginConfig.GuiSettings settings) {
        this.settings = settings;
    }

    public int getPage() {
        return page == null ? -1 : page.index();
    }

    /** Only rebuild controls when one of their placeholders or arrow states can change. */
    boolean updatePage(CatalogLayout.Page page) {
        if (page.equals(this.page)) {
            return false;
        }
        this.page = page;
        return true;
    }

    public int getInfoSlot() {
        return settings.layout().info();
    }

    public int getNextSlot() {
        return settings.layout().next();
    }

    public int getPrevSlot() {
        return settings.layout().previous();
    }

    public boolean hasNext() {
        return page != null && page.hasNext();
    }

    public boolean hasPrev() {
        return getPage() > 0;
    }

    void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @NotNull
    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
