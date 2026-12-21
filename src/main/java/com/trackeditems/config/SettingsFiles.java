package com.trackeditems.config;

import com.trackeditems.TrackedItemsPlugin;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Stage upgrades and missing defaults in memory until the entire configuration validates. */
final class SettingsFiles {
    private static final int VERSION = 4;
    private static final Map<String, String> OLD_MESSAGES = Map.of(
            "reset-confirm", "&fAre you sure you want to reset &nall&r &ftracked items? Type \"&aconfirm&f\" to confirm.",
            "reload-failed", "{prefix}&cReload failed. Your previous settings are still active. Check the server log.",
            "reloaded", "{prefix}&aReloaded config.yml and messages.yml.");

    private final TrackedItemsPlugin plugin;
    private final Document config, menus, messages, integrations;
    private final int version;

    SettingsFiles(TrackedItemsPlugin plugin) throws IOException, InvalidConfigurationException {
        this.plugin = plugin;
        config = new Document(plugin, "config.yml");
        menus = new Document(plugin, "guis.yml");
        messages = new Document(plugin, "messages.yml");
        integrations = new Document(plugin, "integrations.yml");
        version = config.fresh ? VERSION : config.yaml.getInt("config-version", 0);
        if (version > VERSION) {
            throw new InvalidConfigurationException("This config.yml was written by a newer version of TrackedItems.");
        }
        for (String key : List.of("gui", "tracked-item-lore")) {
            if (!config.yaml.contains(key)) {
                continue;
            }
            if (version >= VERSION) {
                throw new InvalidConfigurationException("Move " + key + " from config.yml to guis.yml.");
            }
            // A pre-existing guis.yml wins, including after a previously interrupted upgrade.
            menus.merge(config.yaml, key, false);
            config.yaml.set(key, null);
            config.changed = true;
        }
        OLD_MESSAGES.forEach((key, old) -> {
            boolean previousReply = key.equals("reloaded") && "{prefix}&aReloaded config.yml, guis.yml and messages.yml."
                    .equals(messages.yaml.get(key));
            if ((previousReply || old.equals(messages.yaml.get(key))) && messages.defaults.isString(key)) {
                messages.yaml.set(key, messages.defaults.getString(key));
                messages.changed = true;
            }
        });
        if (version < VERSION) {
            config.updateHint("config-version", "1. Give the catalog a name under gui.title.",
                    "  1. Edit guis.yml for the catalog title, layout and item lore.");
            config.updateHint("settings.number-style", "Existing items keep their original styling when you reload.",
                    "Existing items keep their original styling when you reload.",
                    "For a bold gradient, try \"&l<gradient:#FF7A00:#FFD166>\". The closing tag is automatic.");
            if (menus.fresh) {
                menus.updateHint("gui.title", "Name at the top of the menu. Try \"&6&lServer Relics\".",
                        "For a gradient, try \"<gradient:#FF7A00:#FFD166>Server Relics</gradient>\".");
            }
            messages.updateHint("prefix", "The catalog and death announcements live in config.yml.",
                    "Catalog settings are in guis.yml. Death announcements are in config.yml.");
            messages.updateHint("no-next-page", "set gui.hide-arrows-when-unavailable to true in config.yml.",
                    "set gui.hide-arrows-when-unavailable to true in guis.yml.");
        }
        for (Document file : List.of(config, menus, messages, integrations)) {
            boolean upgrading = version < VERSION && (file == config || (file == menus && menus.fresh));
            file.merge(file.defaults, null, upgrading);
        }
    }

    YamlConfiguration config() { return config.yaml; }
    YamlConfiguration menus() { return menus.yaml; }
    YamlConfiguration messages() { return messages.yaml; }
    YamlConfiguration integrations() { return integrations.yaml; }

    void save() throws IOException {
        Files.createDirectories(config.path.getParent());
        if (version < VERSION) {
            String name = "config-backup-v" + version;
            Path backup = config.path.resolveSibling(name + ".yml");
            if (Files.exists(backup)) {
                backup = Files.createTempFile(config.path.getParent(), name + "-", ".yml");
            }
            Files.copy(config.path, backup, StandardCopyOption.REPLACE_EXISTING);
            config.yaml.set("config-version", VERSION);
            config.changed = true;
            plugin.getLogger().info("Previous settings saved in " + backup.getFileName());
        }
        // Always save the migrated sections before removing them from config.yml.
        menus.save();
        messages.save();
        integrations.save();
        config.save();
    }

    private static final class Document {
        final Path path;
        final String bundled;
        final YamlConfiguration yaml = new YamlConfiguration();
        final YamlConfiguration defaults = new YamlConfiguration();
        final boolean fresh;
        boolean changed;

        Document(TrackedItemsPlugin plugin, String name) throws IOException, InvalidConfigurationException {
            path = plugin.getDataFolder().toPath().resolve(name);
            try (InputStream resource = plugin.getResource(name)) {
                if (resource == null) {
                    throw new IOException("Missing bundled " + name);
                }
                bundled = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
            }
            defaults.options().parseComments(true);
            defaults.loadFromString(bundled);
            fresh = Files.notExists(path);
            yaml.options().parseComments(true);
            if (!fresh) {
                try {
                    yaml.load(path.toFile());
                } catch (InvalidConfigurationException ex) {
                    if (name.equals("integrations.yml")) {
                        // Parser diagnostics can include entire lines containing credentials.
                        throw new InvalidConfigurationException("Check the YAML syntax in integrations.yml.");
                    }
                    throw new InvalidConfigurationException("Check the YAML syntax in " + name + ".", ex);
                }
            }
        }

        // Replace only known lines from older bundled help, leaving server owners' notes intact.
        void updateHint(String key, String original, String... revised) {
            List<String> comments = new ArrayList<>(yaml.getComments(key));
            for (int i = 0; i < comments.size(); i++) {
                String line = comments.get(i);
                if (line != null && line.trim().equals(original)) {
                    comments.remove(i);
                    comments.addAll(i, List.of(revised));
                    yaml.setComments(key, comments);
                    changed = true;
                    return;
                }
            }
        }

        void merge(YamlConfiguration source, String section, boolean addComments)
                throws InvalidConfigurationException {
            // Load the original text on a new install to keep all formatting and examples intact.
            if (source == defaults && fresh && !changed) {
                yaml.loadFromString(bundled);
                return;
            }
            for (String key : source.getKeys(true)) {
                if (section != null && !key.equals(section) && !key.startsWith(section + ".")) {
                    continue;
                }
                if (yaml.contains(key)) {
                    if (source == defaults) {
                        checkType(path.getFileName().toString(), key, defaults, yaml);
                    } else if (source.isConfigurationSection(key) && !yaml.isConfigurationSection(key)) {
                        throw new InvalidConfigurationException("In guis.yml, set " + key + " to an indented section.");
                    }
                    if (addComments && yaml.getComments(key).isEmpty() && yaml.getInlineComments(key).isEmpty()
                            && !source.getComments(key).isEmpty()) {
                        yaml.setComments(key, source.getComments(key));
                        changed = true;
                    }
                    continue;
                }
                if (source.isConfigurationSection(key)) {
                    yaml.createSection(key);
                } else {
                    yaml.set(key, source.get(key));
                }
                yaml.setComments(key, source.getComments(key));
                yaml.setInlineComments(key, source.getInlineComments(key));
                changed = true;
            }
        }

        void save() throws IOException {
            if (!changed && !fresh) {
                return;
            }
            Path temp = Files.createTempFile(path.getParent(), path.getFileName().toString(), ".tmp");
            try {
                if (fresh && !changed) {
                    Files.writeString(temp, bundled);
                } else {
                    yaml.save(temp.toFile());
                }
                try {
                    Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        }
    }

    // Bukkit's typed getters silently substitute defaults for mistyped values.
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
        } else if (defaults.isList(key) && !key.equals("gui.item-slots") && (!(yaml.get(key) instanceof List<?> lines)
                || lines.stream().anyMatch(line -> !(line instanceof String)))) {
            expected = "a list of quoted lines or []";
        } else {
            return;
        }
        throw new InvalidConfigurationException("In " + file + ", set " + key + " to " + expected + ".");
    }
}
