package com.trackeditems.config;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.platform.ServerPlatform;
import com.trackeditems.tracking.TrackingManager;
import com.trackeditems.util.ItemKeys;
import org.bukkit.command.CommandSender;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PluginConfigTest {
    @TempDir Path folder;
    private final TrackedItemsPlugin plugin = mock(TrackedItemsPlugin.class);
    private final PluginConfig config = new PluginConfig(plugin);
    private final CommandSender sender = mock(CommandSender.class);

    @BeforeEach
    void setup() throws IOException {
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getLogger()).thenReturn(mock(Logger.class));
        var description = mock(PluginDescriptionFile.class);
        when(plugin.getDescription()).thenReturn(description);
        when(description.getName()).thenReturn("TrackedItems");
        when(description.getVersion()).thenReturn("1.2");
        when(description.getAuthors()).thenReturn(List.of("Alex", "Steve"));
        resource("config.yml", """
                config-version: 2
                gui:
                  info-item:
                    name: Catalog
                    lore: [Default]
                broadcasts:
                  # Announce drops
                  enabled: true
                  death-drop: 'Dropped {item}'
                """);
        resource("messages.yml", """
                prefix: '&6Default'
                # Help text
                about: ['{prefix} {plugin} {version} by {authors}']
                """);
        Files.writeString(folder.resolve("config.yml"), "config-version: 2\ngui:\n  info-item:\n    lore: []\n");
        Files.writeString(folder.resolve("messages.yml"), "prefix: '&aCustom' # keep me\n");
    }

    private void resource(String name, String yaml) {
        when(plugin.getResource(name)).thenAnswer(call -> new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void mergesMissingDefaultsAndCommentsWithoutReplacingCustomChoices() throws IOException {
        assertTrue(config.reload());
        assertEquals("Catalog", config.gui().infoItem().name);
        assertTrue(config.gui().infoItem().lore.isEmpty());
        assertEquals("Dropped {item}", config.getDeathBroadcast());
        config.sendAbout(sender);
        verify(sender).sendMessage("§aCustom TrackedItems 1.2 by Alex, Steve");
        String messages = Files.readString(folder.resolve("messages.yml"));
        assertTrue(messages.contains("# keep me"));
        assertTrue(messages.contains("# Help text"));
        assertTrue(Files.readString(folder.resolve("config.yml")).contains("# Announce drops"));
    }

    @Test
    void acceptsEmptyHelpAndLeavesCompleteFilesUntouched() throws IOException {
        Path messages = folder.resolve("messages.yml");
        String custom = "prefix: 'Mine'\nabout: []\n# Keep exact formatting\n";
        Files.writeString(messages, custom);
        assertTrue(config.reload());
        config.sendAbout(sender);
        verifyNoInteractions(sender);
        assertEquals(custom, Files.readString(messages));
    }

    @Test
    void badHelpPreservesLiveSettingsAndBothFiles() throws IOException {
        assertTrue(config.reload());
        String partial = "broadcasts:\n  enabled: false\n";
        Files.writeString(folder.resolve("config.yml"), partial);
        Files.writeString(folder.resolve("messages.yml"), "about: 'not a list'\n");
        assertFalse(config.reload());
        assertEquals("Dropped {item}", config.getDeathBroadcast());
        assertEquals(partial, Files.readString(folder.resolve("config.yml")));
        assertEquals("about: 'not a list'\n", Files.readString(folder.resolve("messages.yml")));
    }

    @Test
    void correctsTheOldResetHintWithoutReplacingCustomPrompts() throws IOException {
        resource("messages.yml", """
                reset-confirm: 'Run /ti reset confirm to remove {count} records.'
                about: []
                """);
        Path messages = folder.resolve("messages.yml");
        Files.writeString(messages, """
                reset-confirm: '&fAre you sure you want to reset &nall&r &ftracked items? Type "&aconfirm&f" to confirm.'
                """);
        assertTrue(config.reload());
        assertEquals("Run /ti reset confirm to remove 2 records.", config.message("reset-confirm", "{count}", "2"));
        Files.writeString(messages, "reset-confirm: 'Custom confirmation'\n");
        assertTrue(config.reload());
        assertEquals("Custom confirmation", config.message("reset-confirm"));
    }

    @Test
    void mutedDropsStillClearTheOwnerAndSchedulePersistence() throws IOException {
        Files.writeString(folder.resolve("config.yml"), "config-version: 2\nbroadcasts:\n  enabled: false\n");
        assertTrue(config.reload());
        assertNull(config.getDeathBroadcast());
        when(plugin.getPlatform()).thenReturn(new ServerPlatform());
        DataManager data = mock(DataManager.class);
        ItemKeys keys = mock(ItemKeys.class);
        PlayerDeathEvent event = mock(PlayerDeathEvent.class);
        ItemStack item = mock(ItemStack.class);
        when(event.getDrops()).thenReturn(List.of(item));
        when(keys.getId(item)).thenReturn(1);
        UUID alex = UUID.randomUUID();
        TrackedItem record = new TrackedItem(1, alex, "Alex", 1, alex, "Alex", 1, "", "Gem");
        when(data.get(1)).thenReturn(record);
        new TrackingManager(plugin, config, data, keys).handleDeath(event);
        assertFalse(record.hasCurrentOwner());
        verify(data).requestSave();
        verify(event, never()).getEntity();
    }
}
