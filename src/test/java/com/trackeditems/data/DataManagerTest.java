package com.trackeditems.data;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.platform.ServerTasks;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemFactory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.util.stream.IntStream;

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
        ServerTasks scheduler = mock(ServerTasks.class);
        Runnable cancel = mock(Runnable.class);
        when(plugin.getTasks()).thenReturn(scheduler);
        when(scheduler.later(any())).thenReturn(cancel);
        data.load();
        data.put(item(data.reserveNextId()));
        data.requestSave();
        data.put(item(data.reserveNextId()));
        data.requestSave();

        var callback = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).later(callback.capture());
        callback.getValue().run();
        DataManager reloaded = new DataManager(plugin);
        reloaded.load();
        assertEquals(2, reloaded.size());

        data.remove(2);
        data.requestSave();
        assertTrue(data.save());
        verify(cancel).run();
        reloaded.load();
        assertEquals(1, reloaded.size());
    }

    @Test
    void concurrentRegionsReserveDistinctIdsAndPersistTheNewestCatalog() throws Exception {
        data.load();
        CyclicBarrier start = new CyclicBarrier(4);
        try (var regions = Executors.newFixedThreadPool(4)) {
            List<Future<Boolean>> writes = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                writes.add(regions.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    for (int j = 0; j < 25; j++) {
                        data.put(item(data.reserveNextId()));
                        data.getAllSorted();
                    }
                    return data.save();
                }));
            }
            for (Future<Boolean> write : writes) {
                assertTrue(write.get(10, TimeUnit.SECONDS));
            }
        }
        DataManager reloaded = new DataManager(plugin);
        reloaded.load();
        assertEquals(IntStream.rangeClosed(1, 100).boxed().toList(),
                reloaded.getAllSorted().stream().map(TrackedItem::getId).toList());
        assertEquals(101, reloaded.reserveNextId());
    }

    @Test
    void drainKeepsOldEntriesSeparateFromNewAssignments() {
        data.load();
        TrackedItem old = item(data.reserveNextId());
        data.put(old);
        data.getAllSorted();
        Map<Integer, TrackedItem> removed = data.drain();
        TrackedItem fresh = item(data.reserveNextId());
        data.put(fresh);
        assertEquals(Map.of(1, old), removed);
        assertEquals(List.of(fresh), data.getAllSorted());
        assertEquals(2, fresh.getId());
    }

    @Test
    void ownershipViewsRemainCoherentAcrossTransfersAndDrops() {
        TrackedItem record = item(1);
        var previous = record.getOwnership();
        record.setCurrentOwner(ORIGINAL, "Alex");
        var transferred = record.getOwnership();
        record.clearCurrentOwner();
        assertEquals(new TrackedItem.Ownership(CURRENT, "Steve", 200L), previous);
        assertEquals(ORIGINAL, transferred.uuid());
        assertEquals("Alex", transferred.name());
        assertNull(record.getOwnership().uuid());
        assertNull(record.getOwnership().name());
    }

    @Test
    void newSnapshotsRoundTripThroughBukkitYaml() {
        ItemStack source = mock(ItemStack.class);
        when(source.serialize()).thenReturn(Map.of("type", "GOLDEN_APPLE", "amount", 1));
        String encoded = TrackedItem.encodeSnapshot(source);
        TrackedItem record = new TrackedItem(1, ORIGINAL, "Alex", 100L, CURRENT, "Steve", 200L,
                encoded, "Golden Apple");
        try (var stacks = mockStatic(ItemStack.class)) {
            stacks.when(() -> ItemStack.deserialize(argThat(values -> "GOLDEN_APPLE".equals(values.get("type")))))
                    .thenReturn(source);
            assertSame(source, record.toSnapshotItem());
        }
    }

    @Test
    void spigotUsesThePreviewAndPreservesTheOriginalPaperBytes() {
        String yaml = "paper: AQID\npreview: minecraft:golden_apple\n";
        String encoded = "yaml1:" + Base64.getEncoder().encodeToString(yaml.getBytes(StandardCharsets.UTF_8));
        data.load();
        data.put(new TrackedItem(1, ORIGINAL, "Alex", 100L, CURRENT, "Steve", 200L, encoded, "Golden Apple"));
        restart();
        ItemFactory factory = mock(ItemFactory.class);
        ItemStack preview = mock(ItemStack.class);
        when(factory.createItemStack("minecraft:golden_apple")).thenReturn(preview);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getItemFactory).thenReturn(factory);
            assertSame(preview, data.get(1).toSnapshotItem());
        }
        assertEquals(encoded, data.get(1).getSnapshotBase64());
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
