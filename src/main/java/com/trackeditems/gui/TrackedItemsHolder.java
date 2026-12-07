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
    private int page = -1;
    private final int infoSlot;
    private final int nextSlot;
    private final int prevSlot;
    private boolean hasNext;

    private Inventory inventory;

    public TrackedItemsHolder(PluginConfig.GuiSettings settings, int infoSlot, int nextSlot, int prevSlot) {
        this.settings = settings;
        this.infoSlot = infoSlot;
        this.nextSlot = nextSlot;
        this.prevSlot = prevSlot;
    }

    public int getPage() {
        return page;
    }

    void setPage(int page, boolean hasNext) {
        this.page = page;
        this.hasNext = hasNext;
    }

    public int getInfoSlot() {
        return infoSlot;
    }

    public int getNextSlot() {
        return nextSlot;
    }

    public int getPrevSlot() {
        return prevSlot;
    }

    public boolean hasNext() {
        return hasNext;
    }

    public boolean hasPrev() {
        return page > 0;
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
