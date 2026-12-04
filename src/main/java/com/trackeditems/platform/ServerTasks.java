package com.trackeditems.platform;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.function.Consumer;

/** Repeating and delayed tasks return a handle that cancels the task when run. */
public interface ServerTasks {
    Runnable repeat(Runnable action, long delay, long period);

    Runnable later(Runnable action);

    /** Run next tick, or release the caller's pending state if the player logs out. */
    void nextTick(Player player, Runnable action, Runnable retired);

    void runFor(Player player, Runnable action);

    default void forEachPlayer(Consumer<Player> action) {
        for (Player player : List.copyOf(Bukkit.getOnlinePlayers())) {
            runFor(player, () -> action.accept(player));
        }
    }

    default boolean isFolia() {
        return false;
    }
}
