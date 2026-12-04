package com.trackeditems.platform;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.util.ItemKeys;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.List;

/** Optional Paper classes are loaded only when the server provides that API. */
public class ServerPlatform {
    public static ServerPlatform detect() {
        if (!hasClass("io.papermc.paper.event.player.PlayerInventorySlotChangeEvent")) {
            return new ServerPlatform();
        }
        try {
            return Class.forName("com.trackeditems.platform.PaperPlatform")
                    .asSubclass(ServerPlatform.class).getConstructor().newInstance();
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot initialize Paper support", ex);
        }
    }

    protected static boolean hasClass(String name) {
        try {
            Class.forName(name, false, ServerPlatform.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException missing) {
            return false;
        }
    }

    public ServerTasks tasks(Plugin plugin) {
        return new BukkitTasks(plugin);
    }

    public ItemKeys itemKeys(Plugin plugin) {
        return new ItemKeys(plugin);
    }

    public void registerEvents(TrackedItemsPlugin plugin) {
        // Spigot uses the regular inventory events in TrackingListener.
    }

    public List<ItemStack> keptItems(PlayerDeathEvent event) {
        return List.of();
    }
}
