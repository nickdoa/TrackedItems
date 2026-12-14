package com.trackeditems.gui;

import com.trackeditems.gui.GuiManager.NavigationSlots;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NavigationSlotsTest {
    @ParameterizedTest
    @ValueSource(ints = {2, 3, 4, 5, 6})
    void defaultsCenterTheBookBetweenTheArrows(int rows) {
        int start = (rows - 1) * 9;
        assertEquals(new NavigationSlots(start + 4, start + 5, start + 3),
                NavigationSlots.resolve(start, -1, -1, -1));
    }

    @Test
    void anExplicitNextArrowTakesPriorityOverTheAutomaticBook() {
        assertEquals(new NavigationSlots(50, 49, 51), NavigationSlots.resolve(45, -1, 49, -1));
    }

    @Test
    void anExplicitPreviousArrowTakesPriorityOverTheAutomaticNextArrow() {
        assertEquals(new NavigationSlots(49, 51, 50), NavigationSlots.resolve(45, -1, -1, 50));
    }

    @Test
    void keepsTheSixRowExampleFromTheConfig() {
        assertEquals(new NavigationSlots(49, 53, 45), NavigationSlots.resolve(45, 49, 53, 45));
    }

    @Test
    void theBookWinsTiesThenTheNextArrow() {
        assertEquals(new NavigationSlots(52, 53, 51), NavigationSlots.resolve(45, 52, 52, 52));
        assertEquals(new NavigationSlots(49, 46, 48), NavigationSlots.resolve(45, -1, 46, 46));
    }

    @Test
    void invalidChoicesFallBackAndArrowsWrapAcrossTheBottomRow() {
        assertEquals(new NavigationSlots(13, 14, 12), NavigationSlots.resolve(9, -3, 18, 8));
        assertEquals(new NavigationSlots(17, 9, 16), NavigationSlots.resolve(9, 17, -1, -1));
        assertEquals(new NavigationSlots(9, 10, 17), NavigationSlots.resolve(9, 9, -1, -1));
    }
}
