package com.trackeditems.gui;

import com.trackeditems.config.PluginConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CatalogLayoutTest {
    @Test
    void decorationsReserveTheirSlotsInDefaultLayouts() {
        CatalogLayout layout = CatalogLayout.resolve(2, 13, -1, -1, List.of(), List.of(1, 3, 13));
        assertEquals(List.of(0, 2, 4, 5, 6, 7, 8), layout.itemSlots());
        assertEquals(7, layout.capacity());
        assertEquals(14, layout.info());
        assertEquals(15, layout.next());
        assertEquals(16, layout.previous());
        assertEquals(List.of(9, 10, 11, 12, 17), layout.fillerSlots());
    }

    @Test
    void customLayoutKeepsTheConfiguredOrderAndFillsOnlyUnassignedSlots() {
        List<Integer> items = new ArrayList<>(List.of(17, 4, 16, 3));
        CatalogLayout layout = CatalogLayout.resolve(2, 1, 2, 0, items, List.of(5, 15));
        items.clear();
        assertEquals(List.of(17, 4, 16, 3), layout.itemSlots());
        assertEquals(List.of(6, 7, 8, 9, 10, 11, 12, 13, 14), layout.fillerSlots());
        assertThrows(UnsupportedOperationException.class, () -> layout.itemSlots().clear());
        assertThrows(UnsupportedOperationException.class, () -> layout.fillerSlots().clear());
    }

    @Test
    void automaticButtonsCanUseAnotherRowWhenTheBottomRowIsFull() {
        CatalogLayout layout = CatalogLayout.resolve(2, -1, -1, -1, range(9, 18), List.of(4));
        assertEquals(5, layout.info());
        assertEquals(6, layout.next());
        assertEquals(7, layout.previous());
    }

    @Test
    void rejectsOverlappingSlotsAndIdentifiesTheProblem() {
        var conflict = assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, 2, -1, -1, List.of(2), List.of()));
        assertTrue(conflict.getMessage().contains("slot 2"));
        assertTrue(conflict.getMessage().contains("info"));
        assertTrue(conflict.getMessage().contains("tracked item"));

        assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, 3, 3, -1, List.of(2), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, 3, -1, -1, List.of(2), List.of(3)));
        assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, -1, -1, -1, List.of(2), List.of(2)));
        assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, -1, -1, -1, List.of(2, 2), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, -1, -1, -1, List.of(), List.of(3, 3)));
    }

    @ParameterizedTest
    @ValueSource(ints = {-2, 18})
    void rejectsOutOfBoundsPositionsInCustomLayouts(int slot) {
        assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, slot, -1, -1, List.of(2), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, -1, -1, -1, List.of(slot), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, -1, -1, -1, List.of(), List.of(slot)));
    }

    @Test
    void insufficientSpaceForItemsOrButtonsFailsDuringConfiguration() {
        assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, -1, -1, -1, List.of(), range(0, 9)));
        assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, -1, -1, -1, List.of(), range(9, 16)));
        assertThrows(IllegalArgumentException.class,
                () -> CatalogLayout.resolve(2, -1, -1, -1, range(0, 16), List.of()));
    }

    @Test
    void pageNumbersAreOneBasedAndClampWhenTheLastPageDisappears() {
        CatalogLayout layout = CatalogLayout.resolve(2, -1, -1, -1, List.of(12, 4), List.of());
        String template = "{page}/{pages} ({total})";
        assertEquals("1/1 (0)", layout.page(-1, 0).format(template));
        assertEquals("3/3 (5)", layout.page(2, 5).format(template));
        assertEquals("2/2 (4)", layout.page(2, 4).format(template));
        assertTrue(layout.page(0, 4).hasNext());
        assertFalse(layout.page(1, 4).hasNext());
    }

    @Test
    void controlsRefreshWhenTotalsChangeEvenIfArrowsAreUnchanged() {
        CatalogLayout layout = CatalogLayout.resolve(2, 8, 7, 6, List.of(12, 4), List.of());
        var settings = mock(PluginConfig.GuiSettings.class);
        when(settings.layout()).thenReturn(layout);
        TrackedItemsHolder holder = new TrackedItemsHolder(settings);
        assertEquals(8, holder.getInfoSlot());
        assertEquals(7, holder.getNextSlot());
        assertEquals(6, holder.getPrevSlot());
        assertTrue(holder.updatePage(layout.page(0, 3)));
        assertFalse(holder.updatePage(layout.page(0, 3)));
        assertTrue(holder.updatePage(layout.page(0, 4)));
        assertTrue(holder.updatePage(layout.page(0, 5)));
        assertTrue(holder.updatePage(layout.page(1, 5)));
        assertTrue(holder.hasNext());
        assertTrue(holder.hasPrev());
    }

    private static List<Integer> range(int start, int end) {
        return IntStream.range(start, end).boxed().toList();
    }
}
