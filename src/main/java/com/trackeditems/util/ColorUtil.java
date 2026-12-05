package com.trackeditems.util;

import com.trackeditems.platform.ItemPresentation;
import org.bukkit.ChatColor;
import org.bukkit.inventory.meta.ItemMeta;

/** Legacy configuration colors and the server's item text implementation. */
public final class ColorUtil {
    private static final ItemPresentation TEXT = loadPresentation();

    private ColorUtil() {
    }

    public static String legacy(String input) {
        return input == null ? "" : ChatColor.translateAlternateColorCodes('&', input);
    }

    public static ItemPresentation text() {
        return TEXT;
    }

    private static ItemPresentation loadPresentation() {
        // Check the server API itself. Other plugins may bring Adventure to Spigot.
        try {
            ItemMeta.class.getMethod("displayName");
        } catch (NoSuchMethodException spigot) {
            return new ItemPresentation();
        }
        try {
            return Class.forName("com.trackeditems.platform.PaperItemPresentation")
                    .asSubclass(ItemPresentation.class).getConstructor().newInstance();
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot load Paper item presentation", ex);
        }
    }
}
