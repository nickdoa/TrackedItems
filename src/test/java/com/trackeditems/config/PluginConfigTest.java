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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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
                config-version: 3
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
    void upgradesAnOlderCatalogWithDocumentedDefaultsAndKeepsTheOriginalBackup() throws IOException {
        when(plugin.getResource("config.yml")).thenAnswer(call -> getClass().getResourceAsStream("/config.yml"));
        // Empty materials select the built-in defaults without requiring a live server registry.
        String old = """
                config-version: 2
                settings:
                  # Check twice a minute during tournaments
                  scan-interval: 30
                  ignore-admins: false
                gui:
                  title: "&bTrophies"
                  rows: 4
                  info-item: {material: "", lore: []}
                  filler: {material: ""}
                  previous-page: {material: ""}
                  next-page: {material: ""}
                """;
        Path file = Files.writeString(folder.resolve("config.yml"), old);
        assertTrue(config.reload());
        assertEquals(old, Files.readString(folder.resolve("config-backup-v2.yml")));
        assertFalse(config.isIgnoreAdmins());
        assertEquals("§bTrophies", config.gui().title());
        assertEquals(4, config.gui().rows());
        assertTrue(config.gui().infoItem().lore.isEmpty());
        assertEquals("&6&l[#12] ", config.numberPrefix(12));
        assertEquals("&a{player}", config.gui().ownerFormat());
        assertEquals(1, config.gui().refreshIntervalSeconds());
        String upgraded = Files.readString(file);
        assertTrue(upgraded.contains("# Check twice a minute during tournaments"));
        assertTrue(upgraded.contains("# Use 2 to 6 rows"));
        assertTrue(upgraded.contains("number-style:"));
        assertTrue(upgraded.contains("owner-format:"));
        assertTrue(upgraded.contains("refresh-interval:"));
        assertTrue(config.reload());
        assertEquals(upgraded, Files.readString(file));
    }

    @Test
    void editsControlOnlyTheNumberStyleAndCatalogPresentation() throws IOException {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, """
                config-version: 3
                settings:
                  number-style: "&d&l"
                gui:
                  refresh-interval: 3
                tracked-item-lore:
                  owner-format: "&b<{player}>"
                """);
        assertTrue(config.reload());
        assertEquals("&d&l[#9] ", config.numberPrefix(9));
        assertEquals("&b<{player}>", config.gui().ownerFormat());
        assertEquals(3, config.gui().refreshIntervalSeconds());
        assertEquals(30, config.getScanIntervalSeconds());

        Files.writeString(file, "settings: {number-style: \"\"}\n");
        assertTrue(config.reload());
        assertEquals("[#9] ", config.numberPrefix(9));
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
    void invalidYamlPointsToTheFileAndKeepsWorkingSettings() throws IOException {
        assertTrue(config.reload());
        Files.writeString(folder.resolve("messages.yml"), "about: [");
        assertTrue(config.reloadWithError().contains("messages.yml"));
        assertEquals("§aCustom", config.message("prefix"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            config.yml   | settings.ignore-admins   | settings: {ignore-admins: "false"}
            config.yml   | settings.number-style    | settings: {number-style: "purple"}
            config.yml   | gui.rows                 | gui: {rows: four}
            config.yml   | gui.refresh-interval     | gui: {refresh-interval: 0}
            config.yml   | gui.info-item.slot       | gui: {info-item: {slot: "3"}}
            config.yml   | gui.info-item.lore       | gui: {info-item: {lore: [ok, false]}}
            config.yml   | tracked-item-lore.lines  | tracked-item-lore: {lines: oops}
            config.yml   | tracked-item-lore.owner-format | tracked-item-lore: {owner-format: "{name}"}
            config.yml   | broadcasts.enabled       | broadcasts: {enabled: "true"}
            messages.yml | prefix                   | prefix: false
            messages.yml | about                    | about: [1, 2]
            """)
    void rejectsInvalidEditsUsingTheShippedDefaults(String file, String key, String edit) throws IOException {
        assertTrue(config.reload());
        when(plugin.getResource(file)).thenAnswer(call -> getClass().getResourceAsStream("/" + file));
        Path target = folder.resolve(file);
        Files.writeString(target, edit);
        String error = config.reloadWithError();
        assertNotNull(error);
        assertTrue(error.contains(file) && error.contains(key), error);
        assertEquals("§aCustom", config.message("prefix"));
        assertEquals("Dropped {item}", config.getDeathBroadcast());
        assertEquals(edit, Files.readString(target));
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
