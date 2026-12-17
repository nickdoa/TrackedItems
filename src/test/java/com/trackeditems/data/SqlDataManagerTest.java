package com.trackeditems.data;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.config.StorageSettings;
import com.trackeditems.config.StorageSettings.Backend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SqlDataManagerTest {
    @TempDir Path folder;

    private TrackedItemsPlugin plugin() {
        var plugin = mock(TrackedItemsPlugin.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        return plugin;
    }

    @Test
    void yamlImportPreservesNumbersAndDoesNotChangeTheSource() throws Exception {
        var plugin = plugin();
        var old = new DataManager(plugin);
        old.load();
        old.put(SqlCatalogTest.item(10));
        old.reserveNextId();
        assertTrue(old.save());
        Path file = folder.resolve("data.yml");
        String original = Files.readString(file);
        var db = new SqlDataManager(plugin, SqlCatalogTest.settings(Backend.SQLITE, true));
        db.load();
        try {
            assertEquals(10, db.getAllSorted().getFirst().getId());
            assertEquals(-1, db.tryReserve());
            var called = new CountDownLatch(1);
            db.requestIds(UUID.randomUUID(), 2, called::countDown);
            assertTrue(called.await(5, TimeUnit.SECONDS));
            assertEquals(12, db.tryReserve());
            assertEquals(13, db.tryReserve());
            assertEquals(-1, db.tryReserve());
            db.put(SqlCatalogTest.item(12));
            db.get(12).clearCurrentOwner();
            db.ownerChanged(db.get(12));
        } finally {
            db.close();
        }
        var reloaded = new SqlDataManager(plugin, SqlCatalogTest.settings(Backend.SQLITE, false));
        reloaded.load();
        try {
            assertNull(reloaded.get(12).getCurrentOwner());
            assertEquals(14, reloaded.reserveNextId());
            assertEquals(original, Files.readString(file));
        } finally {
            reloaded.close();
        }
    }

    @Test @EnabledIfEnvironmentVariable(named = "TI_TEST_MYSQL_PORT", matches = "[0-9]+")
    void sharedMySql() { share(SqlCatalogTest.settings(Backend.MYSQL, false)); }

    @Test void sharedConnections() { share(SqlCatalogTest.settings(Backend.SQLITE, false)); }

    private void share(StorageSettings settings) {
        var a = new SqlDataManager(plugin(), settings);
        var b = new SqlDataManager(plugin(), settings);
        var cleanup = new AtomicReference<Map<Integer, TrackedItem>>();
        try {
            a.load();
            b.load();
            b.start(cleanup::set);
            a.put(SqlCatalogTest.item(a.reserveNextId()));
            b.put(SqlCatalogTest.item(b.reserveNextId()));
            assertTrue(a.save());
            assertTrue(b.save());
            assertTrue(a.save());
            assertEquals(2, a.size());
            assertEquals(2, b.size());
            var firstOwner = b.get(1).getOwnership();
            a.get(1).setCurrentOwner(UUID.randomUUID(), "Bob");
            a.ownerChanged(a.get(1));
            assertTrue(a.save());
            assertNull(b.removeChecked(1, firstOwner));
            assertEquals("Bob", b.get(1).getCurrentOwnerName());
            assertNotNull(a.remove(1));
            assertTrue(b.save());
            assertNotNull(cleanup.get().get(1));
            assertNull(b.get(1));
            assertEquals(1, a.clearAll());
            assertTrue(b.save());
            assertEquals(0, b.size());
            assertEquals(3, b.reserveNextId());
        } finally {
            a.close();
            b.close();
        }
    }
}
