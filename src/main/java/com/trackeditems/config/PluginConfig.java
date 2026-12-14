package com.trackeditems.config;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.util.ColorUtil;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
    // The original prompt suggested typing a chat message instead of running the command.
    private static final String OLD_RESET_PROMPT =
            "&fAre you sure you want to reset &nall&r &ftracked items? Type \"&aconfirm&f\" to confirm.";
    private static final String OLD_RELOAD_ERROR =
            "{prefix}&cReload failed. Your previous settings are still active. Check the server log.";

    private final TrackedItemsPlugin plugin;

    public record GuiSettings(String title, int rows, boolean hideArrowsWhenUnavailable,
                              GuiItemSpec filler, GuiItemSpec infoItem, GuiItemSpec nextPage,
                              GuiItemSpec previousPage, String noneText, List<String> loreLines) {
    }

    private record Settings(int scanIntervalSeconds, boolean ignoreAdmins, GuiSettings gui,
                            @Nullable String deathBroadcast, Map<String, String> messages, List<String> about) {
    }

    private record LoadedFile(File file, YamlConfiguration yaml, int version, boolean changed) {}

    // Region threads always see a complete configuration, including message defaults.
    private volatile Settings settings;

    public PluginConfig(TrackedItemsPlugin plugin) {
        this.plugin = plugin;
    }

    /** (Re)reads config.yml and messages.yml from disk and caches values. */
    public boolean reload() {
        return reloadWithError() == null;
    }

    /** Return a short diagnostic for the admin, or null on success. */
    @Nullable
    public synchronized String reloadWithError() {
        try {
            // Parse both files before changing the live settings or making a backup.
            LoadedFile configFile = readFile("config.yml");
            LoadedFile messagesFile = readFile("messages.yml");
            YamlConfiguration cfg = configFile.yaml();
            YamlConfiguration newMessages = messagesFile.yaml();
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
            for (String key : newMessages.getKeys(false)) {
                if (newMessages.get(key) instanceof String value) {
                    messages.put(key, value);
                }
            }
            var meta = plugin.getDescription();
            String authors = meta.getAuthors().isEmpty() ? "Unknown" : String.join(", ", meta.getAuthors());
            List<String> about = newMessages.getStringList("about").stream()
                    .map(line -> ColorUtil.legacy(line.replace("{prefix}", messages.getOrDefault("prefix", ""))
                            .replace("{plugin}", meta.getName()).replace("{version}", meta.getVersion())
                            .replace("{authors}", authors)))
                    .toList();
            Settings next = new Settings(
                    Math.max(1, cfg.getInt("settings.scan-interval", 30)),
                    cfg.getBoolean("settings.ignore-admins", true), gui,
                    cfg.getBoolean("broadcasts.enabled", true) ? cfg.getString("broadcasts.death-drop",
                            "&6&l[Tracked Items] &e{player} &7has died and dropped {item}") : null,
                    Map.copyOf(messages), about);
            saveChanges(configFile);
            saveChanges(messagesFile);
            settings = next;
            return null;
        } catch (InvalidConfigurationException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to read TrackedItems settings", ex);
            return ex.getMessage() == null ? "Check the YAML in the server log." : ex.getMessage();
        } catch (IOException | IllegalArgumentException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to read TrackedItems settings", ex);
            return "Could not load the settings. Check the server log.";
        }
    }

    private LoadedFile readFile(String name) throws IOException, InvalidConfigurationException {
        File file = new File(plugin.getDataFolder(), name);
        if (!file.exists()) {
            plugin.saveResource(name, false);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().parseComments(true);
        try {
            yaml.load(file);
        } catch (InvalidConfigurationException ex) {
            throw new InvalidConfigurationException("Check the YAML syntax in " + name + ".", ex);
        }
        int version = name.equals("config.yml") ? yaml.getInt("config-version", 0) : CONFIG_VERSION;
        boolean changed = false;
        InputStream resource = plugin.getResource(name);
        if (resource != null) {
            try (var reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
                YamlConfiguration defaults = new YamlConfiguration();
                defaults.options().parseComments(true);
                defaults.load(reader);
                if (name.equals("messages.yml") && OLD_RESET_PROMPT.equals(yaml.getString("reset-confirm"))
                        && defaults.isString("reset-confirm")) {
                    yaml.set("reset-confirm", defaults.getString("reset-confirm"));
                    changed = true;
                }
                if (name.equals("messages.yml") && OLD_RELOAD_ERROR.equals(yaml.getString("reload-failed"))
                        && defaults.isString("reload-failed")) {
                    yaml.set("reload-failed", defaults.getString("reload-failed"));
                    changed = true;
                }
                // Missing fields inherit both the value and the documentation in the jar.
                for (String key : defaults.getKeys(true)) {
                    if (yaml.contains(key)) {
                        checkType(name, key, defaults, yaml);
                        continue;
                    }
                    if (defaults.isConfigurationSection(key)) {
                        yaml.createSection(key);
                    } else {
                        yaml.set(key, defaults.get(key));
                    }
                    yaml.setComments(key, defaults.getComments(key));
                    yaml.setInlineComments(key, defaults.getInlineComments(key));
                    changed = true;
                }
            }
        }
        return new LoadedFile(file, yaml, version, changed);
    }

    // Bukkit getters silently substitute defaults for values of the wrong type.
    // Check against the bundled YAML first so an incorrect edit never looks successful.
    private static void checkType(String file, String key, YamlConfiguration defaults, YamlConfiguration yaml)
            throws InvalidConfigurationException {
        String expected;
        if (defaults.isConfigurationSection(key) && !yaml.isConfigurationSection(key)) {
            expected = "an indented section";
        } else if (defaults.isInt(key) && !yaml.isInt(key)) {
            expected = "a whole number without quotes";
        } else if (defaults.isBoolean(key) && !yaml.isBoolean(key)) {
            expected = "true or false without quotes";
        } else if (defaults.isString(key) && !yaml.isString(key)) {
            expected = "text in quotes";
        } else if (defaults.isList(key) && (!(yaml.get(key) instanceof List<?> lines)
                || lines.stream().anyMatch(line -> !(line instanceof String)))) {
            expected = "a list of quoted lines or []";
        } else {
            return;
        }
        throw new InvalidConfigurationException("In " + file + ", set " + key + " to " + expected + ".");
    }

    /** Only replace a file after all settings have validated and the new file is complete. */
    private void saveChanges(LoadedFile source) throws IOException {
        int version = source.version();
        if (!source.changed() && version >= CONFIG_VERSION) {
            return;
        }
        Path file = source.file().toPath();
        if (version < CONFIG_VERSION) {
            File backup = new File(plugin.getDataFolder(), "config-backup-v" + version + ".yml");
            if (backup.exists()) {
                backup = File.createTempFile("config-backup-v" + version + "-", ".yml", plugin.getDataFolder());
            }
            Files.copy(file, backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
            source.yaml().set("config-version", CONFIG_VERSION);
            plugin.getLogger().info("Previous settings saved in " + backup.getName());
        }
        Path temp = Files.createTempFile(file.getParent(), source.file().getName(), ".tmp");
        try {
            source.yaml().save(temp.toFile());
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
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

    /** A disabled announcement still permits the ownership update. */
    @Nullable
    public String getDeathBroadcast() {
        return settings.deathBroadcast();
    }

    // ---- messages ----

    public void sendAbout(CommandSender sender) {
        settings.about().forEach(sender::sendMessage);
    }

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
