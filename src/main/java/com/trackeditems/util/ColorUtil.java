package com.trackeditems.util;

import com.trackeditems.platform.ItemPresentation;
import org.bukkit.ChatColor;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Legacy configuration colors and the server's item text implementation. */
public final class ColorUtil {
    private static final String RGB = "([a-f0-9]{6})";
    private static final String OPEN_GRADIENT = "<gradient:#" + RGB + ":#" + RGB + ">";
    private static final Pattern STYLE = Pattern.compile(
            "(?i)(?:&[0-9a-fk-or]|&#" + RGB + "|<#" + RGB + ">)*+(?:" + OPEN_GRADIENT + ")?");
    private static final Pattern TAG_HEX = Pattern.compile("(?i)<#" + RGB + ">");
    private static final Pattern HEX = Pattern.compile("(?i)&#" + RGB);
    private static final Pattern GRADIENT = Pattern.compile("(?i)((?:&[k-o]){0,5})" + OPEN_GRADIENT);
    private static final Pattern END_GRADIENT = Pattern.compile("(?i)</gradient>");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{[\\w-]+}");
    private static final Pattern PLAYER = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+");
    // Keep placeholders intact until the configured formatting has been applied.
    private static final Pattern TOKEN = Pattern.compile("(?is)(&(?:#[a-f0-9]{6}|[0-9a-fk-or]))|"
            + PLACEHOLDER.pattern() + "|.");
    private static final int MAX_GRADIENT_LENGTH = 256;
    private static final ItemPresentation TEXT = loadPresentation();

    private ColorUtil() {
    }

    public static String legacy(String input) {
        if (input == null) {
            return "";
        }
        if (input.indexOf('<') >= 0) {
            input = TAG_HEX.matcher(input).replaceAll("&#$1").replace("<b>", "&l").replace("</b>", "&r");
            input = gradients(input);
        }
        if (input.contains("&#")) {
            input = HEX.matcher(input).replaceAll(match -> {
                StringBuilder color = new StringBuilder("§x");
                for (char digit : match.group(1).toCharArray()) {
                    color.append('§').append(Character.toLowerCase(digit));
                }
                return color.toString();
            });
        }
        return input.indexOf('&') < 0 ? input : ChatColor.translateAlternateColorCodes('&', input);
    }

    /** Names and other runtime values may contain literal markup or other placeholders. */
    public static String legacy(String template, String... replacements) {
        if (replacements.length == 0 || template == null) {
            return legacy(template);
        }
        // Known-safe values can take part in a gradient one character at a time.
        if (template.indexOf('<') >= 0) {
            for (int i = 0; i + 1 < replacements.length; i += 2) {
                String key = replacements[i];
                String value = replacements[i + 1];
                if (switch (key) {
                    case "{player}" -> PLAYER.matcher(value).matches();
                    case "{id}", "{count}" -> NUMBER.matcher(value).matches();
                    default -> false;
                }) {
                    template = template.replace(key, value);
                }
            }
        }
        return PLACEHOLDER.matcher(legacy(template)).replaceAll(match -> {
            for (int i = 0; i + 1 < replacements.length; i += 2) {
                if (match.group().equals(replacements[i])) {
                    // Names saved by older Paper versions used ampersand colors.
                    return Matcher.quoteReplacement(ChatColor.translateAlternateColorCodes('&', replacements[i + 1]));
                }
            }
            return match.group();
        });
    }

    /** A number style can end with one opening gradient tag, but cannot change the number itself. */
    public static boolean isStyle(String codes) {
        return codes != null && STYLE.matcher(codes).matches();
    }

    public static String numberPrefix(String style, int id) {
        String close = GRADIENT.matcher(style).find() ? "</gradient>" : "";
        return style + "[#" + id + "]" + close + " ";
    }

    private static String gradients(String input) {
        Matcher start = GRADIENT.matcher(input);
        Matcher end = END_GRADIENT.matcher(input);
        int remaining = MAX_GRADIENT_LENGTH;
        int cursor = 0;
        StringBuilder out = new StringBuilder();
        while (start.find(cursor) && end.find(start.end())) {
            out.append(input, cursor, start.start());
            String body = start.group(1) + input.substring(start.end(), end.start());
            Matcher tokens = TOKEN.matcher(body);
            int length = 0;
            while (length <= remaining && tokens.find()) {
                if (tokens.start(1) < 0) {
                    length++;
                }
            }
            // Limit the total number of expanded characters even across several spans.
            if (length > remaining) {
                out.append("&#").append(start.group(2)).append(body);
            } else {
                int from = Integer.parseInt(start.group(2), 16);
                int to = Integer.parseInt(start.group(3), 16);
                appendGradient(out, tokens.reset(), from, to, length);
                remaining -= length;
            }
            out.append("&r");
            cursor = end.end();
        }
        return cursor == 0 ? input : out.append(input, cursor, input.length()).toString();
    }

    private static void appendGradient(StringBuilder out, Matcher tokens, int from, int to, int length) {
        int position = 0;
        String styles = "";
        while (tokens.find()) {
            if (tokens.start(1) >= 0) {
                // A new color clears legacy decorations. Reapply each active one once per character.
                char code = Character.toLowerCase(tokens.group().charAt(1));
                if (code < 'k' || code > 'o') {
                    styles = "";
                } else if (styles.indexOf(code) < 0) {
                    styles += "&" + code;
                }
                continue;
            }
            float ratio = (float) position++ / Math.max(1, length - 1);
            // Emit the wire format directly instead of running a second hex conversion per glyph.
            out.append("§x");
            for (int shift = 16; shift >= 0; shift -= 8) {
                int first = (from >> shift) & 255;
                int last = (to >> shift) & 255;
                int channel = Math.round(first + (last - first) * ratio);
                out.append('§').append(Character.forDigit(channel >> 4, 16));
                out.append('§').append(Character.forDigit(channel & 15, 16));
            }
            out.append(styles).append(tokens.group());
        }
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
