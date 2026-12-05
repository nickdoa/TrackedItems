package com.trackeditems.platform;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.util.ItemKeys;
import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.List;

public final class PaperPlatform extends ServerPlatform {
    static boolean hasItemMethod(String method) {
        try {
            ItemStack.class.getMethod(method);
            return true;
        } catch (NoSuchMethodException missing) {
            return false;
        }
    }

    @Override
    public ServerTasks tasks(Plugin plugin) {
        return hasClass("io.papermc.paper.threadedregions.RegionizedServer")
                ? new FoliaTasks(plugin) : super.tasks(plugin);
    }

    @Override
    public ItemKeys itemKeys(Plugin plugin) {
        if (!hasItemMethod("getPersistentDataContainer")) {
            return super.itemKeys(plugin);
        }
        return new ItemKeys(plugin) {
            @Override
            protected int readTags(ItemStack item) {
                // Paper exposes a read-only view without copying the entire ItemMeta.
                var tags = item.getPersistentDataContainer();
                if (tags.has(idKey, PersistentDataType.INTEGER)) {
                    return tags.getOrDefault(idKey, PersistentDataType.INTEGER, NONE);
                }
                return tags.has(templateKey, PersistentDataType.BYTE) ? TEMPLATE : NONE;
            }
        };
    }

    @Override
    public void registerEvents(TrackedItemsPlugin plugin) {
        plugin.getServer().getPluginManager().registerEvents(new Listener() {
            // Includes items granted directly by commands and other plugins.
            @EventHandler
            public void onSlotChange(PlayerInventorySlotChangeEvent event) {
                if (plugin.getItemKeys().isManaged(event.getNewItemStack())) {
                    plugin.getTrackingManager().scheduleProcess(event.getPlayer());
                }
            }
        }, plugin);
    }

    @Override
    public List<ItemStack> keptItems(PlayerDeathEvent event) {
        return event.getItemsToKeep();
    }
}
