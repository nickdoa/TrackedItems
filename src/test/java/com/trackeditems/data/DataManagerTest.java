package com.trackeditems.data;

import com.trackeditems.TrackedItemsPlugin;
import org.bukkit.Server;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DataManagerTest {
    private static final UUID ORIGINAL = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID CURRENT = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @TempDir Path folder;
    private TrackedItemsPlugin plugin;
    private DataManager data;

    @BeforeEach
    void setUp() {
        plugin = mock(TrackedItemsPlugin.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        data = new DataManager(plugin);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "next-id: 1\nitems: []\n",
            "next-id: 2\nitems: [",
            "next-id: 2\nitems:\n  '1':\n    id: 1\n    original-owner-uuid: bad-uuid\n",
            "next-id: 2\nitems:\n  '1':\n    id: 0\n    original-owner-uuid: 00000000-0000-0000-0000-000000000001\n"
    })
    void failedLoadProtectsExistingFileEvenDuringShutdown(String invalid) throws IOException {
        Path file = Files.writeString(folder.resolve("data.yml"), invalid);
        assertThrows(IllegalStateException.class, data::load);
        data.save();
        assertEquals(invalid, Files.readString(file));
    }

    @Test
    void savesChangesInOneBatchAndFlushesPendingChangesOnShutdown() {
        Server server = mock(Server.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        BukkitTask task = mock(BukkitTask.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTask(eq(plugin), any(Runnable.class))).thenReturn(task);
        data.load();
        data.put(item(data.reserveNextId()));
        data.requestSave();
        data.put(item(data.reserveNextId()));
        data.requestSave();

        var callback = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).runTask(eq(plugin), callback.capture());
        callback.getValue().run();
        DataManager reloaded = new DataManager(plugin);
        reloaded.load();
        assertEquals(2, reloaded.size());

        data.remove(2);
        data.requestSave();
        assertTrue(data.save());
        verify(task).cancel();
        reloaded.load();
        assertEquals(1, reloaded.size());
    }

    @Test
    void persistsOwnershipAndSnapshotsAcrossRestart() {
        data.load();
        data.put(item(data.reserveNextId()));
        TrackedItem dropped = item(data.reserveNextId());
        dropped.clearCurrentOwner();
        data.put(dropped);
        restart();

        assertEquals(2, data.size());
        TrackedItem owned = data.get(1);
        assertEquals(ORIGINAL, owned.getOriginalOwner());
        assertEquals("Alex", owned.getOriginalOwnerName());
        assertEquals(100L, owned.getOriginalTimestamp());
        assertEquals(CURRENT, owned.getCurrentOwner());
        assertEquals("Steve", owned.getCurrentOwnerName());
        assertEquals(200L, owned.getCurrentTimestamp());
        assertEquals("AQID", owned.getSnapshotBase64());
        assertEquals("§6Golden Apple", owned.getLastName());
        assertNull(data.get(2).getCurrentOwner());
        assertNull(data.get(2).getCurrentOwnerName());
        assertEquals(dropped.getCurrentTimestamp(), data.get(2).getCurrentTimestamp());
    }

    @Test
    void resetDoesNotReuseIdsOfItemsOutsideOnlineInventories() {
        data.load();
        data.put(item(data.reserveNextId()));
        assertEquals(1, data.clearAll());
        restart();

        assertEquals(0, data.size());
        assertEquals(2, data.reserveNextId());
    }

    @Test
    void sortedCatalogReflectsAdditionsReplacementsAndRemovals() {
        data.load();
        TrackedItem first = item(1);
        TrackedItem second = item(2);
        data.put(second);
        assertEquals(List.of(second), data.getAllSorted());
        data.put(first);
        assertEquals(List.of(first, second), data.getAllSorted());
        TrackedItem replacement = item(1);
        data.put(replacement);
        assertEquals(List.of(replacement, second), data.getAllSorted());
        data.remove(2);
        assertEquals(List.of(replacement), data.getAllSorted());
        data.clearAll();
        assertTrue(data.getAllSorted().isEmpty());
    }

    private void restart() {
        data.save();
        data = new DataManager(plugin);
        data.load();
    }

    private static TrackedItem item(int id) {
        return new TrackedItem(id, ORIGINAL, "Alex", 100L, CURRENT, "Steve", 200L,
                "AQID", "§6Golden Apple");
    }
}
