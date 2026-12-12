package com.trackeditems.tracking;

import com.trackeditems.gui.TrackedItemsHolder;
import com.trackeditems.util.ItemKeys;
import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Wires the various Bukkit events to the {@link TrackingManager}. Most events
 * simply schedule a one-tick-later re-scan of the affected player so ownership
 * and number assignment are detected promptly; the periodic scan is the backstop.
 */
public class TrackingListener implements Listener {

    private final TrackingManager tracking;
    private final ItemKeys keys;

    public TrackingListener(TrackingManager tracking, ItemKeys keys) {
        this.tracking = tracking;
        this.keys = keys;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        tracking.scheduleProcess(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (keys.isManaged(event.getItem().getItemStack())) {
            tracking.scheduleProcess(player);
        }
    }

    // Covers direct inventory grants from crates, commands and other plugins.
    @EventHandler
    public void onSlotChange(PlayerInventorySlotChangeEvent event) {
        if (keys.isManaged(event.getNewItemStack())) {
            tracking.scheduleProcess(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        // Our own catalog GUI is read-only and handled by GuiListener.
        if (event.getView().getTopInventory().getHolder(false) instanceof TrackedItemsHolder) {
            return;
        }
        if (keys.isManaged(event.getCurrentItem()) || keys.isManaged(event.getCursor())) {
            tracking.scheduleProcess(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getView().getTopInventory().getHolder(false) instanceof TrackedItemsHolder) {
            return;
        }
        if (keys.isManaged(event.getOldCursor())) {
            tracking.scheduleProcess(player);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }
        if (event.getView().getTopInventory().getHolder(false) instanceof TrackedItemsHolder) {
            return;
        }
        // After interacting with a container, re-scan in case a tracked item changed hands.
        tracking.scheduleProcess(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        tracking.handleManualDrop(event.getItemDrop().getItemStack());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        tracking.handleDeath(event);
    }
}
