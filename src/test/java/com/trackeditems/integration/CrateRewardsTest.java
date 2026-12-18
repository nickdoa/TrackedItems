package com.trackeditems.integration;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.api.TrackedItemsApi;
import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.platform.BukkitTasks;
import org.bukkit.Server;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CrateRewardsTest {
    @Test
    void consoleDeliveryResolvesAnOnlineWinnerAndScansAFreshCopy(@TempDir Path folder) throws Exception {
        var plugin = mock(TrackedItemsPlugin.class);
        var server = mock(Server.class);
        var config = mock(PluginConfig.class);
        var sender = mock(ConsoleCommandSender.class);
        var winner = mock(Player.class);
        var inventory = mock(PlayerInventory.class);
        var api = mock(TrackedItemsApi.class);
        var stack = mock(ItemStack.class);
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getPluginConfig()).thenReturn(config);
        when(plugin.getTasks()).thenReturn(new BukkitTasks(plugin));
        when(server.getPlayerExact("Alex")).thenReturn(winner);
        when(winner.getName()).thenReturn("Alex");
        when(winner.isOnline()).thenReturn(true);
        when(winner.getInventory()).thenReturn(inventory);
        when(inventory.firstEmpty()).thenReturn(3);
        when(stack.getAmount()).thenReturn(1);
        when(api.isTemplate(stack)).thenReturn(true);
        var rewards = new CrateRewards(plugin, api);
        rewards.change("comet", "encoded");
        try (var snapshots = mockStatic(TrackedItem.class)) {
            snapshots.when(() -> TrackedItem.decodeSnapshot("encoded")).thenReturn(stack);
            rewards.command(sender, new String[]{"reward", "give", "Alex", "comet"});
            verify(inventory).setItem(3, stack);
            verify(api).scan(winner);
            verify(config).send(sender, "reward-delivered", "{key}", "comet", "{player}", "Alex");
        }
        rewards.command(sender, new String[]{"reward", "give", "Lee", "comet"});
        verify(config).send(sender, "reward-offline", "{player}", "Lee");
    }

    @Test
    void savedCopiesSurviveRestartAndCannotBeAccidentallyReplaced(@TempDir Path folder) throws Exception {
        var plugin = mock(TrackedItemsPlugin.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        var api = mock(TrackedItemsApi.class);
        var rewards = new CrateRewards(plugin, api);
        assertEquals("reward-saved", rewards.change("comet", "yaml1:first"));
        assertEquals("reward-exists", rewards.change("comet", "other"));
        assertTrue(Files.readString(folder.resolve("rewards.yml")).contains("yaml1:first"));
        var restarted = new CrateRewards(plugin, api);
        assertEquals(List.of("comet"), restarted.names());
        assertEquals("reward-deleted", restarted.change("comet", null));
        assertTrue(new CrateRewards(plugin, api).names().isEmpty());
    }
}
