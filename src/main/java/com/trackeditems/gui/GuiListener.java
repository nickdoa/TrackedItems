package com.trackeditems.gui;

import com.trackeditems.config.PluginConfig;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;

/**
 * Protects the catalog GUI from item theft/movement and handles page
 * navigation. While the GUI is open, every click in the view is cancelled, so
 * filler panes, arrows, the info book and displayed tracked items can never be
 * taken or rearranged.
 */
public class GuiListener implements Listener {

    private final PluginConfig config;
    private final GuiManager gui;

    public GuiListener(PluginConfig config, GuiManager gui) {
        this.config = config;
        this.gui = gui;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof TrackedItemsHolder holder)) {
            return;
        }

        // Nothing in this GUI is ever movable.
        event.setCancelled(true);

        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        int raw = event.getRawSlot();
        if (raw < 0 || raw >= top.getSize()) {
            // Click landed in the player's own inventory; cancelled, nothing else to do.
            return;
        }

        // Redraw the cancelled view in place. Opening a new inventory from
        // InventoryClickEvent can interfere with the active transaction.
        if (raw == holder.getNextSlot()) {
            if (holder.hasNext()) {
                gui.showPage(holder, holder.getPage() + 1);
            } else if (!holder.settings.hideArrowsWhenUnavailable()) {
                config.send(player, "no-next-page");
            }
        } else if (raw == holder.getPrevSlot()) {
            if (holder.hasPrev()) {
                gui.showPage(holder, holder.getPage() - 1);
            } else if (!holder.settings.hideArrowsWhenUnavailable()) {
                config.send(player, "no-previous-page");
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof TrackedItemsHolder)) {
            return;
        }
        int topSize = top.getSize();
        for (int slot : event.getRawSlots()) {
            if (slot < topSize) {
                event.setCancelled(true);
                return;
            }
        }
    }
}
