package com.trackeditems.data;

import com.trackeditems.config.StorageSettings;
import com.trackeditems.config.StorageSettings.Backend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class SqlCatalogTest {
    @TempDir Path dir;

    static StorageSettings settings(Backend type, boolean seed) {
        String port = System.getenv().getOrDefault("TI_TEST_MYSQL_PORT", "3306");
        return new StorageSettings(type, seed, 30, "127.0.0.1", Integer.parseInt(port), "ti_test",
                "test_" + UUID.randomUUID().toString().replace("-", ""), "ti",
                System.getenv().getOrDefault("TI_TEST_MYSQL_PASSWORD", ""), "REQUIRED");
    }

    static TrackedItem item(int id) {
        UUID alex = UUID.randomUUID();
        return new TrackedItem(id, alex, "Alex", 1, alex, "Alex", 2, "yaml1:snapshot", "§6Sword 💎");
    }

    @Test void sqlite() throws Exception { exercise(settings(Backend.SQLITE, true)); }

    @Test @EnabledIfEnvironmentVariable(named = "TI_TEST_MYSQL_PORT", matches = "[0-9]+")
    void mysql() throws Exception { exercise(settings(Backend.MYSQL, true)); }

    @Test void migrationRequiresConsentAndAnImportFailureCanBeRetried() throws Exception {
        try (var db = new SqlCatalog(dir, settings(Backend.SQLITE, false))) {
            assertThrows(SQLException.class, () -> db.initialize(() -> new SqlCatalog.Seed(99, List.of())));
        }
        try (var db = new SqlCatalog(dir, settings(Backend.SQLITE, true))) {
            assertThrows(SQLException.class, () -> db.initialize(() -> new SqlCatalog.Seed(99, List.of(item(1), item(1)))));
            db.initialize(() -> new SqlCatalog.Seed(99, List.of(item(3))));
            assertEquals(99, db.reserve(1));
            assertEquals(3, db.exchange(0, List.of()).getFirst().id());
        }
    }

    private void exercise(StorageSettings settings) throws Exception {
        try (var a = new SqlCatalog(dir, settings); var b = new SqlCatalog(dir, settings)) {
            a.initialize(() -> new SqlCatalog.Seed(19, List.of(item(3))));
            b.initialize(() -> fail("A second server must never import local data.yml"));
            try (var pool = Executors.newFixedThreadPool(2)) {
                var left = pool.submit(() -> a.reserve(50));
                var right = pool.submit(() -> b.reserve(50));
                int x = left.get(12, TimeUnit.SECONDS), y = right.get(12, TimeUnit.SECONDS);
                assertEquals(19, Math.min(x, y));
                assertEquals(69, Math.max(x, y));
            }
            var original = a.exchange(0, List.of()).getFirst();
            assertEquals("§6Sword 💎", original.item().getLastName());
            var sword = item(19);
            var fresh = a.exchange(original.revision(), List.of(SqlCatalog.Write.capture(sword, true))).getFirst();
            assertEquals(19, fresh.id());
            var stale = b.exchange(original.revision(), List.of()).getFirst().item();
            sword.setCurrentOwner(UUID.randomUUID(), "Morgan");
            var transfer = a.exchange(fresh.revision(), List.of(SqlCatalog.Write.capture(sword, false))).getFirst();
            stale.clearCurrentOwner();
            assertEquals("Morgan", b.exchange(fresh.revision(), List.of(SqlCatalog.Write.capture(stale, false)))
                    .getFirst().item().getCurrentOwnerName());
            assertEquals(0, b.retire(19, fresh.revision()));
            assertEquals(1, b.retire(19, transfer.revision()));
            assertNull(a.exchange(transfer.revision(), List.of(SqlCatalog.Write.capture(sword, false))).getFirst().item());
            assertEquals(1, b.retire(0, 0));
            assertTrue(a.exchange(0, List.of()).stream().allMatch(row -> row.item() == null));
        }
        try (var again = new SqlCatalog(dir, settings)) {
            again.initialize(() -> fail("restarting must not restore a reset catalog"));
            assertEquals(119, again.reserve(1));
        }
    }
}
