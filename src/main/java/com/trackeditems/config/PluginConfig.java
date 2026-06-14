package com.trackeditems.config;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.util.ColorUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.List;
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
            this.lore = lore;
        }
    }

    private final TrackedItemsPlugin plugin;

    private FileConfiguration messages;

    // settings
    private int scanIntervalSeconds;
    private boolean ignoreAdmins;

    // gui
    private String guiTitle;
    private int guiRows;
    private boolean hideArrowsWhenUnavailable;
    private GuiItemSpec filler;
    private GuiItemSpec infoItem;
    private GuiItemSpec nextPage;
    private GuiItemSpec previousPage;

    // tracked-item-lore
    private String trackedLoreNoneText;
    private List<String> trackedLoreLines;

    // broadcasts
    private String deathBroadcast;

    // messages
    private String messagePrefix;

    public PluginConfig(TrackedItemsPlugin plugin) {
        this.plugin = plugin;
    }

    /** (Re)reads config.yml and messages.yml from disk and caches values. */
    public void reload() {
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        FileConfiguration cfg = plugin.getConfig();

        // messages.yml (saved from resources on first run)
        File messagesFile = new File(plugin.getDataFolder(), "messages.yml");
        if (!messagesFile.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        this.messages = YamlConfiguration.loadConfiguration(messagesFile);

        // --- settings ---
        this.scanIntervalSeconds = Math.max(1, cfg.getInt("settings.scan-interval", 30));
        this.ignoreAdmins = cfg.getBoolean("settings.ignore-admins", true);

        // --- gui ---
        this.guiTitle = cfg.getString("gui.title", "&8Tracked Items");
        this.guiRows = clampRows(cfg.getInt("gui.rows", 6));
        this.hideArrowsWhenUnavailable = cfg.getBoolean("gui.hide-arrows-when-unavailable", false);

        this.filler = readItem(cfg, "gui.filler", Material.BLACK_STAINED_GLASS_PANE);
        this.infoItem = readItem(cfg, "gui.info-item", Material.BOOK);
        this.nextPage = readItem(cfg, "gui.next-page", Material.ARROW);
        this.previousPage = readItem(cfg, "gui.previous-page", Material.ARROW);

        // --- tracked-item-lore ---
        this.trackedLoreNoneText = cfg.getString("tracked-item-lore.none-text", "&7None");
        this.trackedLoreLines = cfg.getStringList("tracked-item-lore.lines");

        // --- broadcasts ---
        this.deathBroadcast = cfg.getString("broadcasts.death-drop",
                "&6&l[Tracked Items] &e{player} &7has died and dropped {item}");

        // --- messages ---
        this.messagePrefix = messages.getString("prefix", "");
    }

    private int clampRows(int rows) {
        if (rows < 1) {
            return 1;
        }
        if (rows > 6) {
            return 6;
        }
        return rows;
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
        Material material = Material.matchMaterial(name.trim().toUpperCase());
        if (material == null) {
            plugin.getLogger().log(Level.WARNING,
                    "Unknown material '" + name + "' in config.yml; using " + def + " instead.");
            return def;
        }
        return material;
    }

    // ---- getters ----

    public int getScanIntervalSeconds() {
        return scanIntervalSeconds;
    }

    public boolean isIgnoreAdmins() {
        return ignoreAdmins;
    }

    public Component getGuiTitle() {
        return ColorUtil.legacy(guiTitle);
    }

    public int getGuiRows() {
        return guiRows;
    }

    public boolean isHideArrowsWhenUnavailable() {
        return hideArrowsWhenUnavailable;
    }

    public GuiItemSpec getFiller() {
        return filler;
    }

    public GuiItemSpec getInfoItem() {
        return infoItem;
    }

    public GuiItemSpec getNextPage() {
        return nextPage;
    }

    public GuiItemSpec getPreviousPage() {
        return previousPage;
    }

    public String getTrackedLoreNoneText() {
        return trackedLoreNoneText;
    }

    public List<String> getTrackedLoreLines() {
        return trackedLoreLines;
    }

    public String getDeathBroadcast() {
        return deathBroadcast;
    }

    // ---- messages ----

    /** Resolves a message key into a component, applying {prefix} and any extra pairs. */
    public Component message(String key, String... replacements) {
        String raw = messages.getString(key, key);
        raw = raw.replace("{prefix}", messagePrefix == null ? "" : messagePrefix);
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
