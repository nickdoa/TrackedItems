package com.trackeditems.integration;

import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.tracking.TrackingManager;
import com.trackeditems.util.ItemKeys;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CatalogServiceTest {
    @Test
    void aLookupIsAnImmutablePointInTime() {
        UUID first = UUID.randomUUID();
        var record = new TrackedItem(1, first, "Alex", 1, first, "Alex", 1, "", "Sword");
        var data = mock(DataManager.class);
        when(data.get(1)).thenReturn(record);
        when(data.getAllSorted()).thenReturn(List.of(record));
        var api = new CatalogService(data, mock(ItemKeys.class), mock(TrackingManager.class));
        var snapshot = api.catalog();
        record.clearCurrentOwner();
        assertEquals(first, snapshot.getFirst().currentOwner());
        assertNull(api.find(1).orElseThrow().currentOwner());
        assertTrue(api.find(2).isEmpty());
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
    }
}
