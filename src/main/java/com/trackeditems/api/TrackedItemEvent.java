package com.trackeditems.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** Local observation on the player's thread. Database refreshes do not replay events. */
public final class TrackedItemEvent extends Event {
    public enum Cause { ASSIGNED, TRANSFERRED, DROPPED, DEATH }

    private static final HandlerList HANDLERS = new HandlerList();
    private final Cause cause;
    private final TrackedItemsApi.Item item;
    private final String player;

    public TrackedItemEvent(Cause cause, TrackedItemsApi.Item item, String player) {
        this.cause = cause;
        this.item = item;
        this.player = player;
    }

    public Cause getCause() { return cause; }
    public TrackedItemsApi.Item getItem() { return item; }
    public String getPlayerName() { return player; }

    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
