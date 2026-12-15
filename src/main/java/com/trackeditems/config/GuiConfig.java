package com.trackeditems.config;

import com.trackeditems.config.PluginConfig.GuiItemSpec;
import com.trackeditems.config.PluginConfig.GuiSettings;
import com.trackeditems.gui.CatalogLayout;
import com.trackeditems.util.ColorUtil;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/** Parse guis.yml once on reload, including the optional per-server decorations. */
final class GuiConfig {
    private static final Pattern SLOT = Pattern.compile("([0-9]{1,2})(?:\\s*-\\s*([0-9]{1,2}))?");
    private final YamlConfiguration yaml;
    private final Logger logger;

    GuiConfig(YamlConfiguration yaml, Logger logger) {
        this.yaml = yaml;
        this.logger = logger;
    }

    GuiSettings read() throws InvalidConfigurationException {
        String ownerFormat = yaml.getString("tracked-item-lore.owner-format", "&a{player}");
        if (!ownerFormat.contains("{player}")) {
            throw invalid("include {player} in tracked-item-lore.owner-format.");
        }
        int refresh = yaml.getInt("gui.refresh-interval", 1);
        if (refresh < 1) {
            throw invalid("set gui.refresh-interval to at least 1 second.");
        }
        int rows = Math.clamp(yaml.getInt("gui.rows", 6), 2, 6);
        GuiItemSpec filler = item("gui.filler", Material.BLACK_STAINED_GLASS_PANE, List.of());
        GuiItemSpec info = item("gui.info-item", Material.BOOK, List.of());
        GuiItemSpec next = item("gui.next-page", Material.ARROW, List.of());
        GuiItemSpec previous = item("gui.previous-page", Material.ARROW, List.of());
        List<Integer> itemSlots = slots("gui.item-slots", rows, true);
        List<GuiItemSpec> decorations = new ArrayList<>();
        List<Integer> reserved = new ArrayList<>();
        var section = yaml.getConfigurationSection("gui.decorations");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                String path = "gui.decorations." + key;
                List<Integer> positions = slots(path + ".slots", rows, false);
                decorations.add(item(path, Material.BLACK_STAINED_GLASS_PANE, positions));
                reserved.addAll(positions);
            }
        }
        CatalogLayout layout;
        try {
            layout = CatalogLayout.resolve(rows, info.slot, next.slot, previous.slot, itemSlots, reserved);
        } catch (IllegalArgumentException ex) {
            throw invalid("check gui.item-slots, decorations and button slots. " + ex.getMessage());
        }
        return new GuiSettings(ColorUtil.legacy(yaml.getString("gui.title", "&8Tracked Items")),
                rows, refresh, yaml.getBoolean("gui.hide-arrows-when-unavailable", false),
                filler, info, next, previous, ownerFormat, yaml.getString("tracked-item-lore.none-text", "&7None"),
                List.copyOf(yaml.getStringList("tracked-item-lore.lines")), layout, List.copyOf(decorations));
    }

    private List<Integer> slots(String key, int rows, boolean optional) throws InvalidConfigurationException {
        if (optional && !yaml.contains(key)) {
            return List.of();
        }
        int limit = rows * 9;
        List<?> values = yaml.getList(key);
        if (values == null || (!optional && values.isEmpty())) {
            throw invalid("set " + key + " to a list of slots, such as [0, \"2-5\"].");
        }
        List<Integer> result = new ArrayList<>();
        for (Object value : values) {
            var range = SLOT.matcher(String.valueOf(value).trim());
            if (!range.matches()) {
                throw invalid("use numbers or ranges like [0, \"2-5\"] in " + key + ".");
            }
            int first = Integer.parseInt(range.group(1));
            int last = range.group(2) == null ? first : Integer.parseInt(range.group(2));
            if (first > last || last >= limit || result.size() + (last - first + 1) > limit) {
                throw invalid("use distinct slots from 0 to " + (limit - 1) + " in " + key + ".");
            }
            for (int slot = first; slot <= last; slot++) {
                result.add(slot);
            }
        }
        return result;
    }

    private GuiItemSpec item(String path, Material fallback, List<Integer> slots) throws InvalidConfigurationException {
        String key = path + ".";
        if ((yaml.contains(key + "material") && !yaml.isString(key + "material"))
                || (yaml.contains(key + "name") && !yaml.isString(key + "name"))) {
            throw invalid("use quoted text for the material and name of " + path + ".");
        }
        if (yaml.contains(key + "lore") && (!(yaml.get(key + "lore") instanceof List<?> lines)
                || lines.stream().anyMatch(line -> !(line instanceof String)))) {
            throw invalid("set " + key + "lore to a list of quoted lines or [].");
        }
        int amount = yaml.getInt(key + "amount", 1);
        if ((yaml.contains(key + "amount") && !yaml.isInt(key + "amount")) || amount < 1 || amount > 64) {
            throw invalid("set " + key + "amount to a whole number from 1 to 64.");
        }
        if (yaml.contains(key + "glow") && !yaml.isBoolean(key + "glow")) {
            throw invalid("set " + key + "glow to true or false.");
        }
        if (yaml.contains(key + "custom-model-data") && !yaml.isInt(key + "custom-model-data")) {
            throw invalid("set " + key + "custom-model-data to a whole number.");
        }
        Material material = fallback;
        String name = yaml.getString(key + "material", "").trim();
        if (!name.isEmpty()) {
            Material candidate = Material.matchMaterial(name);
            if (candidate == Material.AIR && path.equals("gui.filler")) {
                material = Material.AIR;
            } else if (candidate == null || candidate.isAir() || !candidate.isItem()) {
                logger.warning("Invalid " + key + "material '" + name + "' in guis.yml. Using " + fallback + ".");
            } else {
                material = candidate;
            }
        }
        return new GuiItemSpec(material, yaml.getInt(key + "slot", -1), yaml.getString(key + "name", " "),
                yaml.getStringList(key + "lore"), amount, (Integer) yaml.get(key + "custom-model-data"),
                (Boolean) yaml.get(key + "glow"), slots);
    }

    private static InvalidConfigurationException invalid(String message) {
        return new InvalidConfigurationException("In guis.yml, " + message);
    }
}
