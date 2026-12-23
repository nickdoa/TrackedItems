package com.trackeditems.data;

import com.trackeditems.config.StorageSettings;
import com.trackeditems.config.StorageSettings.Backend;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Supplier;

/** A single connection per server. Transactions serialize on the counter row, never on wall clocks. */
final class SqlCatalog implements AutoCloseable {
    record Seed(int next, List<TrackedItem> items) {}
    record Change(int id, long revision, TrackedItem item) {}
    record Write(TrackedItem item, boolean insert) {
        static Write capture(TrackedItem source, boolean insert) {
            var owner = source.getOwnership();
            return new Write(new TrackedItem(source.getId(), source.getOriginalOwner(), source.getOriginalOwnerName(),
                    source.getOriginalTimestamp(), owner.uuid(), owner.name(), owner.timestamp(),
                    source.getSnapshotBase64(), source.getLastName()), insert);
        }
    }

    private final Path folder;
    private final StorageSettings settings;
    private final boolean mysql;
    private final String state;
    private final String records;
    private Connection connection;

    SqlCatalog(Path folder, StorageSettings settings) {
        this.folder = folder;
        this.settings = settings;
        this.mysql = settings.type() == Backend.MYSQL;
        String prefix = mysql ? settings.prefix() : "trackeditems_";
        this.state = prefix + "state";
        this.records = prefix + "items";
    }

    private Connection connect() throws SQLException {
        if (connection != null && connection.isValid(2)) {
            return connection;
        }
        close();
        try {
            Class.forName(mysql ? "com.mysql.cj.jdbc.Driver" : "org.sqlite.JDBC");
        } catch (ClassNotFoundException ex) {
            throw new SQLException("This server is missing its " + settings.type() + " JDBC driver.", ex);
        }
        if (!mysql) {
            connection = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("catalog.db").toAbsolutePath());
        } else {
            Properties properties = new Properties();
            properties.setProperty("user", settings.username());
            properties.setProperty("password", settings.password());
            properties.setProperty("sslMode", settings.sslMode());
            properties.setProperty("connectTimeout", "4000");
            properties.setProperty("socketTimeout", "6000");
            connection = DriverManager.getConnection("jdbc:mysql://" + settings.host() + ":" + settings.port()
                    + "/" + settings.database(), properties);
        }
        return connection;
    }

    @FunctionalInterface
    private interface Transaction<T> { T run(Connection db) throws SQLException; }

    private synchronized <T> T transaction(Transaction<T> operation) throws SQLException {
        try {
            Connection db = connect();
            db.setAutoCommit(false);
            T result = operation.run(db);
            db.commit();
            return result;
        } catch (SQLException | RuntimeException ex) {
            if (connection != null) {
                try { connection.rollback(); } catch (SQLException rollback) { ex.addSuppressed(rollback); }
            }
            close();
            throw ex;
        }
    }

    synchronized void initialize(Supplier<Seed> source) throws SQLException {
        String engine = mysql ? " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4" : "";
        try (Statement sql = connect().createStatement()) {
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS " + state
                    + " (singleton INTEGER PRIMARY KEY, next_id INTEGER NOT NULL, revision BIGINT NOT NULL)" + engine);
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS " + records
                    + " (id INTEGER PRIMARY KEY, revision BIGINT NOT NULL, retired INTEGER NOT NULL,"
                    + " original_uuid VARCHAR(36), original_name TEXT, first_time BIGINT,"
                    + " owner_uuid VARCHAR(36), owner_name TEXT, owner_time BIGINT, snapshot LONGTEXT, label TEXT"
                    + (mysql ? ", INDEX by_revision (revision)" : "") + ")" + engine);
            if (!mysql) {
                sql.executeUpdate("CREATE INDEX IF NOT EXISTS ti_revision ON " + records + " (revision)");
            }
        }
        transaction(db -> {
            try (var sql = db.createStatement()) {
                sql.executeUpdate((mysql ? "INSERT IGNORE INTO " : "INSERT OR IGNORE INTO ") + state
                        + " (singleton,next_id,revision) VALUES (1,0,0)");
                // The no-op update also takes SQLite's write lock before testing for first startup.
                sql.executeUpdate("UPDATE " + state + " SET revision=revision WHERE singleton=1");
                if (counter(sql, "next_id") != 0) {
                    return null;
                }
                Seed seed = source.get();
                if (!settings.importYaml() && (seed.next() > 1 || !seed.items().isEmpty())) {
                    throw new SQLException("Existing data.yml found. To seed a new SQL catalog, set storage.import-yaml to true.");
                }
                for (TrackedItem item : seed.items()) {
                    insert(db, item, 1);
                }
                sql.executeUpdate("UPDATE " + state + " SET next_id=" + seed.next() + ",revision=1 WHERE singleton=1");
            }
            return null;
        });
    }

    private long counter(Statement sql, String column) throws SQLException {
        try (ResultSet rs = sql.executeQuery("SELECT " + column + " FROM " + state + " WHERE singleton=1")) {
            if (!rs.next()) {
                throw new SQLException("Missing catalog state.");
            }
            return rs.getLong(1);
        }
    }

    /** Return the first ID in a contiguous, durably reserved range. */
    int reserve(int count) throws SQLException {
        if (count <= 0) {
            throw new IllegalArgumentException("Expected a positive count.");
        }
        return transaction(db -> {
            try (var sql = db.createStatement()) {
                int affected = sql.executeUpdate("UPDATE " + state + " SET next_id=next_id+" + count
                        + " WHERE singleton=1 AND next_id<=" + (Integer.MAX_VALUE - count));
                if (affected != 1) {
                    throw new SQLException("Cannot allocate more item IDs.");
                }
                return (int) counter(sql, "next_id") - count;
            }
        });
    }

    private long advance(Connection db) throws SQLException {
        try (var sql = db.createStatement()) {
            sql.executeUpdate("UPDATE " + state + " SET revision=revision+1 WHERE singleton=1");
            return counter(sql, "revision");
        }
    }

    /** Only change owners we have actually seen. Conflicts return the latest authoritative row. */
    List<Change> exchange(long cursor, List<Write> writes) throws SQLException {
        return transaction(db -> {
            if (!writes.isEmpty()) {
                long revision = advance(db);
                try (var update = db.prepareStatement("UPDATE " + records
                        + " SET original_name=?,owner_uuid=?,owner_name=?,owner_time=?,revision=?"
                        + " WHERE id=? AND retired=0 AND revision<=?")) {
                    for (Write write : writes) {
                        TrackedItem item = write.item();
                        if (write.insert()) {
                            // A disconnected client can retry after a successful commit with a lost reply.
                            if (!exists(db, item.getId())) {
                                insert(db, item, revision);
                            }
                        } else {
                            bindOwner(update, item, revision);
                            update.setLong(7, cursor);
                            update.addBatch();
                        }
                    }
                    update.executeBatch();
                }
            }
            List<Change> result = new ArrayList<>();
            try (var query = db.prepareStatement("SELECT * FROM " + records + " WHERE revision>? ORDER BY revision,id")) {
                query.setLong(1, cursor);
                try (var rows = query.executeQuery()) {
                    while (rows.next()) {
                        int id = rows.getInt("id");
                        result.add(new Change(id, rows.getLong("revision"), rows.getInt("retired") == 1
                                ? null : read(rows, id)));
                    }
                }
            }
            return result;
        });
    }

    private boolean exists(Connection db, int id) throws SQLException {
        try (var sql = db.prepareStatement("SELECT id FROM " + records + " WHERE id=?")) {
            sql.setInt(1, id);
            try (var row = sql.executeQuery()) {
                return row.next();
            }
        }
    }

    /** Keep a tombstone for servers that have been offline since the removal. */
    int retire(int id, long cursor) throws SQLException {
        return transaction(db -> {
            long revision = advance(db);
            try (var statement = db.prepareStatement("UPDATE " + records
                    + " SET retired=1,revision=?,snapshot=NULL,label=NULL,original_uuid=NULL,original_name=NULL,"
                    + "owner_uuid=NULL,owner_name=NULL WHERE retired=0" + (id == 0 ? "" : " AND id=? AND revision<=?"))) {
                statement.setLong(1, revision);
                if (id != 0) {
                    statement.setInt(2, id);
                    statement.setLong(3, cursor);
                }
                return statement.executeUpdate();
            }
        });
    }

    private static TrackedItem read(ResultSet row, int id) throws SQLException {
        String owner = row.getString("owner_uuid");
        return new TrackedItem(id, UUID.fromString(row.getString("original_uuid")), row.getString("original_name"),
                row.getLong("first_time"), owner == null ? null : UUID.fromString(owner), row.getString("owner_name"),
                row.getLong("owner_time"), row.getString("snapshot"), row.getString("label"));
    }

    private void insert(Connection db, TrackedItem item, long revision) throws SQLException {
        try (var sql = db.prepareStatement("INSERT INTO " + records
                + " (original_name,owner_uuid,owner_name,owner_time,revision,id,original_uuid,first_time,snapshot,label,retired)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?,0)")) {
            bindOwner(sql, item, revision);
            sql.setString(7, item.getOriginalOwner().toString());
            sql.setLong(8, item.getOriginalTimestamp());
            sql.setString(9, item.getSnapshotBase64());
            sql.setString(10, item.getLastName());
            sql.executeUpdate();
        }
    }

    private static void bindOwner(PreparedStatement sql, TrackedItem item, long revision) throws SQLException {
        var owner = item.getOwnership();
        sql.setString(1, item.getOriginalOwnerName());
        sql.setString(2, owner.uuid() == null ? null : owner.uuid().toString());
        sql.setString(3, owner.name());
        sql.setLong(4, owner.timestamp());
        sql.setLong(5, revision);
        sql.setInt(6, item.getId());
    }

    @Override public synchronized void close() {
        if (connection != null) {
            try { connection.close(); } catch (SQLException ignored) { /* Failed connection is discarded. */ }
            connection = null;
        }
    }
}
