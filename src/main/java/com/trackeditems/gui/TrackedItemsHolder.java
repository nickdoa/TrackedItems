package com.trackeditems.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

/**
 * Marker {@link InventoryHolder} that identifies a Tracked Items catalog GUI and
 * carries the state the click listener needs (current page, computed navigation
 * slots, and which arrows are usable on this page).
 */
public class TrackedItemsHolder implements InventoryHolder {

    private int page;
    private final int infoSlot;
    private final int nextSlot;
    private final int prevSlot;
    private boolean hasNext;
    private boolean hasPrev;

    private Inventory inventory;

    public TrackedItemsHolder(int page, int infoSlot, int nextSlot, int prevSlot,
                              boolean hasNext, boolean hasPrev) {
        this.page = page;
        this.infoSlot = infoSlot;
        this.nextSlot = nextSlot;
        this.prevSlot = prevSlot;
        this.hasNext = hasNext;
        this.hasPrev = hasPrev;
    }

    public int getPage() {
        return page;
    }

    void setPage(int page, boolean hasNext) {
        this.page = page;
        this.hasNext = hasNext;
        this.hasPrev = page > 0;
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
        return hasPrev;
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
