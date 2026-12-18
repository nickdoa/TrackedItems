package com.trackeditems.integration;

import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import org.bukkit.OfflinePlayer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TrackedPlaceholdersTest {
    @Test
    void resolvesLiveStatsAndHandlesMissingPlayersAndItems() {
        UUID alex = UUID.randomUUID();
        var item = new TrackedItem(12, alex, "Alex", 1, UUID.randomUUID(), "Lee", 2, "", "Sword");
        var player = mock(OfflinePlayer.class);
        when(player.getUniqueId()).thenReturn(alex);
        var data = mock(DataManager.class);
        when(data.getAllSorted()).thenReturn(List.of(item));
        when(data.size()).thenReturn(1);
        when(data.get(12)).thenReturn(item);
        var expansion = new TrackedPlaceholders(data, "1.2.0");
        assertTrue(expansion.persist());
        assertEquals("1", expansion.onRequest(null, "total"));
        assertEquals("1", expansion.onRequest(player, "first"));
        assertEquals("0", expansion.onRequest(player, "owned"));
        assertEquals("Lee", expansion.onRequest(null, "owner_12"));
        assertEquals("Alex", expansion.onRequest(null, "original_12"));
        assertEquals("Sword", expansion.onRequest(null, "name_12"));
        item.clearCurrentOwner();
        verify(data, times(1)).getAllSorted();
        when(data.catalogVersion()).thenReturn(1L);
        assertEquals("None", expansion.onRequest(null, "owner_12"));
        assertEquals("1", expansion.onRequest(null, "unowned"));
        assertEquals("0", expansion.onRequest(null, "owned"));
        assertEquals("", expansion.onRequest(null, "owner_1"));
        assertNull(expansion.onRequest(null, "owner_xyz"));
        assertNull(expansion.onRequest(null, "unknown_12"));
    }
}
