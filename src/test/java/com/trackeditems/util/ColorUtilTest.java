package com.trackeditems.util;

import org.bukkit.ChatColor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ColorUtilTest {
    private static final String OPEN = "<gradient:#000000:#FFFFFF>";
    private static final String CLOSE = "</gradient>";
    private static final String BLACK = "§x§0§0§0§0§0§0";
    private static final String GRAY = "§x§8§0§8§0§8§0";
    private static final String WHITE = "§x§f§f§f§f§f§f";

    @Test
    void recognizesHexAndBoldAlongsideExistingLegacyCodes() {
        assertEquals("", ColorUtil.legacy(null));
        assertEquals("§6§lOld §r& friends", ColorUtil.legacy("&6&LOld &r& friends"));
        String color = "§x§a§2§0§c§0§0";
        assertEquals(color + "§lOne§r " + color + "Two",
                ColorUtil.legacy("&#A20c00<b>One</b> <#a20C00>Two"));
    }

    @Test
    void leavesMalformedColorsAndUnclosedGradientsReadable() {
        for (String value : List.of("<#123>", "&#123ggg", OPEN + "unclosed",
                "<gradient:#123:#fff>Bad" + CLOSE, "<player>")) {
            assertEquals(value, ColorUtil.legacy(value));
        }
    }

    @Test
    void appliesColorPerCodePointAndReappliesDecorations() {
        String expected = BLACK + "§lA" + GRAY + "§l😀" + WHITE + "§lB§r!";
        assertEquals(expected, ColorUtil.legacy(OPEN + "<b>A😀B</b>" + CLOSE + "!"));
        assertEquals(expected, ColorUtil.legacy("&l" + OPEN + "A😀B" + CLOSE + "!"));
        assertEquals(BLACK + "Z§r", ColorUtil.legacy(OPEN + "Z" + CLOSE));
    }

    @Test
    void capsExpansionAcrossAllGradientsInOneLine() {
        String longText = "x".repeat(257);
        assertEquals(BLACK + longText + "§r", ColorUtil.legacy(OPEN + longText + CLOSE));
        String full = ColorUtil.legacy(OPEN + "x".repeat(256) + CLOSE + OPEN + "YZ" + CLOSE);
        assertTrue(full.endsWith(WHITE + "x§r" + BLACK + "YZ§r"));
    }

    @Test
    void protectsTheRecognizableNumberWhileAllowingAnOpeningGradientTag() {
        for (String style : List.of("", "&6&l", "&#FFAA00&l", "&r<#ffffff>", "&l" + OPEN)) {
            assertTrue(ColorUtil.isStyle(style), style);
            assertEquals("[#123] ", ChatColor.stripColor(ColorUtil.legacy(ColorUtil.numberPrefix(style, 123))));
        }
        assertFalse(ColorUtil.isStyle(null));
        for (String style : List.of("Red", "&6 ", "&z", "&x", "&#FF00", "<#1234567>", OPEN + CLOSE,
                OPEN + OPEN, OPEN + "&l", "<gradient:#zzzzzz:#abcdef>")) {
            assertFalse(ColorUtil.isStyle(style), style);
        }
        assertEquals("&6&l[#1] ", ColorUtil.numberPrefix("&6&l", 1));
        assertEquals("&l" + OPEN + "[#7]" + CLOSE + " ", ColorUtil.numberPrefix("&l" + OPEN, 7));
    }

    @Test
    void interpolatesPlayerAndNumberValuesButNeverParsesMarkupFromItemNames() {
        String expected = BLACK + "A" + GRAY + "l" + WHITE + "i§r";
        assertEquals(expected, ColorUtil.legacy(OPEN + "{player}" + CLOSE, "{player}", "Ali"));
        assertEquals(BLACK + "4" + WHITE + "2§r", ColorUtil.legacy(OPEN + "{id}" + CLOSE, "{id}", "42"));
        String item = OPEN + "<b>$1\\{id}</b>" + CLOSE + "&#ff0000";
        assertEquals("§6" + item + " 7", ColorUtil.legacy("&6{name} {id}", "{name}", item, "{id}", "7"));
        assertEquals(BLACK + item + "§r", ColorUtil.legacy(OPEN + "{name}" + CLOSE, "{name}", item));
        assertEquals(item, ColorUtil.legacy("{player}", "{player}", item));
        assertEquals("§dSword", ColorUtil.legacy("{name}", "{name}", "&dSword"));
    }
}
