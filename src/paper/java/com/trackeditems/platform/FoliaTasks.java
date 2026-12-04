package com.trackeditems.platform;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public record FoliaTasks(Plugin plugin) implements ServerTasks {
    @Override
    public boolean isFolia() {
        return true;
    }

    @Override
    public Runnable repeat(Runnable action, long delay, long period) {
        return Bukkit.getGlobalRegionScheduler()
                .runAtFixedRate(plugin, task -> action.run(), delay, period)::cancel;
    }

    @Override
    public Runnable later(Runnable action) {
        return Bukkit.getGlobalRegionScheduler().run(plugin, task -> action.run())::cancel;
    }

    @Override
    public void nextTick(Player player, Runnable action, Runnable retired) {
        if (!plugin.isEnabled() || !player.getScheduler().execute(plugin, action, retired, 1L)) {
            retired.run();
        }
    }

    @Override
    public void runFor(Player player, Runnable action) {
        if (Bukkit.isOwnedByCurrentRegion(player)) {
            action.run();
        } else if (plugin.isEnabled()) {
            // Entity tasks follow the player if they move between regions.
            nextTick(player, action, () -> {});
        }
    }
}
