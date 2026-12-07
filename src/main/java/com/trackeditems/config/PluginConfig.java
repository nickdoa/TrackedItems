package com.trackeditems.config;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.util.ColorUtil;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * Loads and caches everything from {@code config.yml} and {@code messages.yml}.
 * A single {@link #reload()} re-reads both files and re-populates the cached
 * values so the rest of the plugin always reads from typed getters.
 */
public class PluginConfig {

    /** A configurable GUI item (material + slot + name + lore). */
    public static final class GuiItemSpec {
        public final Material material;
        public final int slot;       // -1 == auto
        public final String name;
        public final List<String> lore;

        GuiItemSpec(Material material, int slot, String name, List<String> lore) {
            this.material = material;
            this.slot = slot;
            this.name = name;
            this.lore = List.copyOf(lore);
        }
    }

    /** Bump this whenever the bundled config.yml defaults change in a way users should get. */
    private static final int CONFIG_VERSION = 2;

    private final TrackedItemsPlugin plugin;

    public record GuiSettings(String title, int rows, boolean hideArrowsWhenUnavailable,
                              GuiItemSpec filler, GuiItemSpec infoItem, GuiItemSpec nextPage,
                              GuiItemSpec previousPage, String noneText, List<String> loreLines) {
    }

    private record Settings(int scanIntervalSeconds, boolean ignoreAdmins, GuiSettings gui,
                            String deathBroadcast, Map<String, String> messages) {
    }

    // Region threads always see a complete configuration, including message defaults.
    private volatile Settings settings;

    public PluginConfig(TrackedItemsPlugin plugin) {
        this.plugin = plugin;
    }

    /** (Re)reads config.yml and messages.yml from disk and caches values. */
    public synchronized boolean reload() {
        try {
            // Parse both files before changing the live settings or making a backup.
            YamlConfiguration cfg = readFile("config.yml");
            YamlConfiguration newMessages = readFile("messages.yml");
            upgradeConfigIfOutdated(cfg);
            GuiSettings gui = new GuiSettings(
                    ColorUtil.legacy(cfg.getString("gui.title", "&8Tracked Items")),
                    Math.clamp(cfg.getInt("gui.rows", 6), 2, 6),
                    cfg.getBoolean("gui.hide-arrows-when-unavailable", false),
                    readItem(cfg, "gui.filler", Material.BLACK_STAINED_GLASS_PANE),
                    readItem(cfg, "gui.info-item", Material.BOOK),
                    readItem(cfg, "gui.next-page", Material.ARROW),
                    readItem(cfg, "gui.previous-page", Material.ARROW),
                    cfg.getString("tracked-item-lore.none-text", "&7None"),
                    List.copyOf(cfg.getStringList("tracked-item-lore.lines")));
            Map<String, String> messages = new HashMap<>();
            newMessages.options().copyDefaults(true);
            for (String key : newMessages.getKeys(false)) {
                String value = newMessages.getString(key);
                if (value != null) {
                    messages.put(key, value);
                }
            }
            settings = new Settings(
                    Math.max(1, cfg.getInt("settings.scan-interval", 30)),
                    cfg.getBoolean("settings.ignore-admins", true), gui,
                    cfg.getString("broadcasts.death-drop",
                            "&6&l[Tracked Items] &e{player} &7has died and dropped {item}"),
                    Map.copyOf(messages));
            return true;
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to read TrackedItems settings", ex);
            return false;
        }
    }

    private YamlConfiguration readFile(String name) throws IOException, InvalidConfigurationException {
        File file = new File(plugin.getDataFolder(), name);
        if (!file.exists()) {
            plugin.saveResource(name, false);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(file);
        InputStream resource = plugin.getResource(name);
        if (resource != null) {
            try (var reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
                YamlConfiguration defaults = new YamlConfiguration();
                defaults.load(reader);
                yaml.setDefaults(defaults);
            }
        }
        return yaml;
    }

    /** Preserve customized settings and only fill in missing defaults after a successful backup. */
    private void upgradeConfigIfOutdated(YamlConfiguration cfg) throws IOException {
        int version = cfg.getInt("config-version", 0);
        if (version >= CONFIG_VERSION) {
            return;
        }

        File file = new File(plugin.getDataFolder(), "config.yml");
        File backup = new File(plugin.getDataFolder(), "config-backup-v" + version + ".yml");
        if (backup.exists()) {
            backup = File.createTempFile("config-backup-v" + version + "-", ".yml", plugin.getDataFolder());
        }
        Files.copy(file.toPath(), backup.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        cfg.options().copyDefaults(true);
        cfg.set("config-version", CONFIG_VERSION);
        cfg.save(file);
        plugin.getLogger().info("Upgraded config.yml. Previous settings saved in " + backup.getName());
    }

    private GuiItemSpec readItem(FileConfiguration cfg, String path, Material def) {
        Material material = parseMaterial(cfg.getString(path + ".material"), def);
        int slot = cfg.getInt(path + ".slot", -1);
        String name = cfg.getString(path + ".name", " ");
        List<String> lore = cfg.getStringList(path + ".lore");
        return new GuiItemSpec(material, slot, name, lore);
    }

    private Material parseMaterial(String name, Material def) {
        if (name == null || name.isEmpty()) {
            return def;
        }
        Material material = Material.matchMaterial(name.trim());
        if (material == null || material.isAir() || !material.isItem()) {
            plugin.getLogger().log(Level.WARNING,
                    "Unknown material '" + name + "' in config.yml; using " + def + " instead.");
            return def;
        }
        return material;
    }

    // ---- getters ----

    public int getScanIntervalSeconds() {
        return settings.scanIntervalSeconds();
    }

    public boolean isIgnoreAdmins() {
        return settings.ignoreAdmins();
    }

    public GuiSettings gui() {
        return settings.gui();
    }

    public int getGuiRows() {
        return gui().rows();
    }

    public GuiItemSpec getFiller() {
        return gui().filler();
    }

    public String getDeathBroadcast() {
        return settings.deathBroadcast();
    }

    // ---- messages ----

    /** Resolves a message key, applying {prefix} and any extra pairs. */
    public String message(String key, String... replacements) {
        Map<String, String> messages = settings.messages();
        String raw = messages.getOrDefault(key, key).replace("{prefix}", messages.getOrDefault("prefix", ""));
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            raw = raw.replace(replacements[i], replacements[i + 1]);
        }
        return ColorUtil.legacy(raw);
    }

    /** Sends a resolved message to a recipient. */
    public void send(CommandSender sender, String key, String... replacements) {
        sender.sendMessage(message(key, replacements));
    }
}
