package com.trackeditems.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NavigationSlotsTest {
    private static List<Integer> buttons(int rows, int info, int next, int previous) {
        CatalogLayout layout = CatalogLayout.resolve(rows, info, next, previous, List.of(), List.of());
        return List.of(layout.info(), layout.next(), layout.previous());
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 3, 4, 5, 6})
    void defaultsCenterTheBookBetweenTheArrows(int rows) {
        int start = (rows - 1) * 9;
        assertEquals(List.of(start + 4, start + 5, start + 3),
                buttons(rows, -1, -1, -1));
    }

    @Test
    void anExplicitNextArrowTakesPriorityOverTheAutomaticBook() {
        assertEquals(List.of(50, 49, 51), buttons(6, -1, 49, -1));
    }

    @Test
    void anExplicitPreviousArrowTakesPriorityOverTheAutomaticNextArrow() {
        assertEquals(List.of(49, 51, 50), buttons(6, -1, -1, 50));
    }

    @Test
    void keepsTheSixRowExampleFromTheConfig() {
        assertEquals(List.of(49, 53, 45), buttons(6, 49, 53, 45));
    }

    @Test
    void theBookWinsTiesThenTheNextArrow() {
        assertEquals(List.of(52, 53, 51), buttons(6, 52, 52, 52));
        assertEquals(List.of(49, 46, 48), buttons(6, -1, 46, 46));
    }

    @Test
    void invalidChoicesFallBackAndArrowsWrapAcrossTheBottomRow() {
        assertEquals(List.of(13, 14, 12), buttons(2, -3, 18, 8));
        assertEquals(List.of(17, 9, 16), buttons(2, 17, -1, -1));
        assertEquals(List.of(9, 10, 17), buttons(2, 9, -1, -1));
    }
}
