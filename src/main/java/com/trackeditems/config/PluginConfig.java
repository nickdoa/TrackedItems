package com.trackeditems.config;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.gui.CatalogLayout;
import com.trackeditems.util.ColorUtil;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/** All player and region threads read the same validated, immutable settings snapshot. */
public class PluginConfig {

    /** A configurable GUI item (material + slot + name + lore). */
    public static final class GuiItemSpec {
        public final Material material;
        public final int slot;       // -1 == auto
        public final String name;
        public final List<String> lore;
        public final int amount;
        @Nullable public final Integer customModelData;
        @Nullable public final Boolean glow;
        public final List<Integer> slots;

        GuiItemSpec(Material material, int slot, String name, List<String> lore, int amount,
                    @Nullable Integer customModelData, @Nullable Boolean glow, List<Integer> slots) {
            this.material = material;
            this.slot = slot;
            this.name = name;
            this.lore = List.copyOf(lore);
            this.amount = amount;
            this.customModelData = customModelData;
            this.glow = glow;
            this.slots = List.copyOf(slots);
        }
    }

    private final TrackedItemsPlugin plugin;

    public record GuiSettings(String title, int rows, int refreshIntervalSeconds, boolean hideArrowsWhenUnavailable,
                              GuiItemSpec filler, GuiItemSpec infoItem, GuiItemSpec nextPage,
                              GuiItemSpec previousPage, String ownerFormat, String noneText, List<String> loreLines,
                              CatalogLayout layout, List<GuiItemSpec> decorations) {
    }

    private record Settings(int scanIntervalSeconds, boolean ignoreAdmins, String numberStyle, GuiSettings gui,
                            @Nullable String deathBroadcast, Map<String, String> messages, List<String> about,
                            Set<String> excludedWorlds, Set<GameMode> excludedModes, Map<String, String> sounds,
                            Integrations integrations) {
    }

    // Region threads always see a complete configuration, including message defaults.
    private volatile Settings settings;

    public PluginConfig(TrackedItemsPlugin plugin) {
        this.plugin = plugin;
    }

    public Integrations integrations() {
        return settings.integrations();
    }

    /** Load all settings together. */
    public boolean reload() {
        return reloadWithError() == null;
    }

    /** Return a short diagnostic for the admin, or null on success. */
    @Nullable
    public synchronized String reloadWithError() {
        try {
            SettingsFiles files = new SettingsFiles(plugin);
            YamlConfiguration cfg = files.config();
            YamlConfiguration newMessages = files.messages();
            String numberStyle = cfg.getString("settings.number-style", "&6&l");
            if (!ColorUtil.isStyle(numberStyle)) {
                throw new InvalidConfigurationException("In config.yml, use color codes or an opening gradient tag "
                        + "for settings.number-style, such as &6&l or <gradient:#FF9900:#FFFF00>.");
            }
            Set<String> worlds = new HashSet<>();
            for (String world : cfg.getStringList("settings.excluded-worlds")) {
                worlds.add(world.trim().toLowerCase(Locale.ROOT));
            }
            Set<GameMode> modes = new HashSet<>();
            for (String mode : cfg.getStringList("settings.excluded-game-modes")) {
                try {
                    modes.add(GameMode.valueOf(mode.trim().toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException ex) {
                    throw new InvalidConfigurationException("In config.yml, use SURVIVAL, CREATIVE, ADVENTURE "
                            + "or SPECTATOR in settings.excluded-game-modes.");
                }
            }
            Map<String, String> sounds = new HashMap<>();
            for (String event : List.of("open", "page", "unavailable", "assigned")) {
                String sound = cfg.getString("sounds." + event, "").trim();
                if (!sound.isEmpty()) {
                    if (!sound.matches("(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+")) {
                        throw new InvalidConfigurationException("In config.yml, set sounds." + event
                                + " to a lowercase sound key like minecraft:ui.button.click or an empty string.");
                    }
                    sounds.put(event, sound);
                }
            }
            GuiSettings gui = new GuiConfig(files.menus(), plugin.getLogger()).read();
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
                    cfg.getBoolean("settings.ignore-admins", true), numberStyle, gui,
                    cfg.getBoolean("broadcasts.enabled", true) ? cfg.getString("broadcasts.death-drop",
                            "&6&l[Tracked Items] &e{player} &7has died and dropped {item}") : null,
                    Map.copyOf(messages), about, Set.copyOf(worlds), Set.copyOf(modes), Map.copyOf(sounds),
                    Integrations.read(files.integrations()));
            if (settings != null && !settings.integrations().storage().equals(next.integrations().storage())) {
                return "Storage changes in integrations.yml require a server restart.";
            }
            files.save();
            settings = next;
            return null;
        } catch (InvalidConfigurationException ex) {
            String error = ex.getMessage() == null ? "Check the YAML in the server log." : ex.getMessage();
            // The YAML parser includes the failing line in its message. Only show that in the console.
            String details = ex.getCause() == null ? "" : "\n" + ex.getCause().getMessage();
            plugin.getLogger().severe("Failed to read TrackedItems settings. " + error + details);
            return error;
        } catch (IOException | IllegalArgumentException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to read TrackedItems settings", ex);
            return "Could not load the settings. Check the server log.";
        }
    }

    /** Exclusions skip claims and transfers, while death drops and admin cleanup still work. */
    public boolean isExcluded(Player player) {
        Settings current = settings;
        return (!current.excludedWorlds().isEmpty()
                && current.excludedWorlds().contains(player.getWorld().getName().toLowerCase(Locale.ROOT)))
                || (!current.excludedModes().isEmpty() && current.excludedModes().contains(player.getGameMode()));
    }

    public void playSound(Player player, String event) {
        String sound = settings.sounds().get(event);
        if (sound != null) {
            player.playSound(player.getLocation(), sound, 1.0f, 1.0f);
        }
    }

    public int getScanIntervalSeconds() {
        return settings.scanIntervalSeconds();
    }

    public boolean isIgnoreAdmins() {
        return settings.ignoreAdmins();
    }

    /** Keep the number itself recognizable on old copies even if the style changes. */
    public String numberPrefix(int id) {
        return ColorUtil.numberPrefix(settings.numberStyle(), id);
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
        return ColorUtil.legacy(raw, replacements);
    }

    /** Sends a resolved message to a recipient. */
    public void send(CommandSender sender, String key, String... replacements) {
        sender.sendMessage(message(key, replacements));
    }
}
