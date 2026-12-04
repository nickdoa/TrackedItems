package com.trackeditems.platform;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public record BukkitTasks(Plugin plugin) implements ServerTasks {
    @Override
    public Runnable repeat(Runnable action, long delay, long period) {
        return plugin.getServer().getScheduler().runTaskTimer(plugin, action, delay, period)::cancel;
    }

    @Override
    public Runnable later(Runnable action) {
        return plugin.getServer().getScheduler().runTask(plugin, action)::cancel;
    }

    @Override
    public void nextTick(Player player, Runnable action, Runnable retired) {
        later(() -> {
            if (player.isOnline()) {
                action.run();
            } else {
                retired.run();
            }
        });
    }

    @Override
    public void runFor(Player player, Runnable action) {
        // Bukkit commands, inventory events and our timers all run on the main thread.
        if (player.isOnline()) {
            action.run();
        }
    }
}
