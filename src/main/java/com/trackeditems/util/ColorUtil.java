package com.trackeditems.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;

/**
 * Translates legacy {@code &}-style colour strings into Adventure
 * {@link Component}s and back. All item-facing components have the default
 * italic decoration disabled so names/lore render cleanly (Minecraft otherwise
 * italicises any custom name/lore).
 */
public final class ColorUtil {

    private static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.legacyAmpersand();

    private ColorUtil() {
    }

    /**
     * Deserializes a legacy {@code &} string into a component with the default
     * italic decoration turned off.
     */
    public static Component legacy(String input) {
        if (input == null) {
            return Component.empty();
        }
        return LEGACY.deserialize(input).decoration(TextDecoration.ITALIC, false);
    }

    /** Convenience for chat messages (keeps the standard italic-off behaviour). */
    public static Component chat(String input) {
        return legacy(input);
    }

    /** Maps a list of legacy strings to a list of components. */
    public static List<Component> legacyList(List<String> input) {
        List<Component> out = new ArrayList<>();
        if (input == null) {
            return out;
        }
        for (String line : input) {
            out.add(legacy(line));
        }
        return out;
    }

    /** Serializes a component back into a legacy {@code &} string (plain-ish). */
    public static String toLegacy(Component component) {
        if (component == null) {
            return "";
        }
        return LEGACY.serialize(component);
    }
}
