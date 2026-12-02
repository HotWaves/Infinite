package com.infinite.data;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Pooled JDBC access for MySQL (production) and SQLite (local development).
 * All methods are blocking and MUST be called from {@link DataExecutor} threads only.
 */
public final class Database implements AutoCloseable {
    public enum Dialect { MYSQL, SQLITE }

    /** Leaderboard columns, in the order of {@link SaveRecord#scores()}. */
    public static final String[] LB_COLUMNS = {
            "lb_lifetime", "lb_production", "lb_purchases", "lb_prestige", "lb_ascension", "lb_singularity"};

    public record SaveRecord(UUID uuid, String name, String json, double[] scores, long updatedAt) {}

    public record Row(String uuid, String name, double score) {}

    private final HikariDataSource ds;
    private final Dialect dialect;
    private final String table;
    private final Logger log;

    public Database(Dialect dialect, HikariConfig cfg, String tablePrefix, Logger log) {
        this.dialect = dialect;
        this.ds = new HikariDataSource(cfg);
        this.table = tablePrefix + "players";
        this.log = log;
    }

    public static HikariConfig sqliteConfig(File file) {
        HikariConfig c = new HikariConfig();
        c.setPoolName("INFINITE-SQLite");
        c.setDriverClassName("org.sqlite.JDBC");
        c.setJdbcUrl("jdbc:sqlite:" + file.getAbsolutePath());
        c.setMaximumPoolSize(1); // SQLite allows one writer; a single connection avoids SQLITE_BUSY
        c.setConnectionInitSql("PRAGMA journal_mode=WAL");
        return c;
    }

    public static HikariConfig mysqlConfig(String host, int port, String database, String user, String password,
                                           int poolSize, boolean ssl) {
        HikariConfig c = new HikariConfig();
        c.setPoolName("INFINITE-MySQL");
        c.setJdbcUrl("jdbc:mysql://" + host + ":" + port + "/" + database
                + "?useSSL=" + ssl + "&allowPublicKeyRetrieval=" + !ssl + "&characterEncoding=utf8&rewriteBatchedStatements=true");
        c.setUsername(user);
        c.setPassword(password);
        c.setMaximumPoolSize(Math.max(2, poolSize));
        c.setMinimumIdle(1);
        c.setConnectionTimeout(10_000);
        c.setMaxLifetime(1_800_000);
        c.addDataSourceProperty("cachePrepStmts", "true");
        c.addDataSourceProperty("prepStmtCacheSize", "250");
        return c;
    }

    public Dialect dialect() { return dialect; }

    // ---------------------------------------------------------------- migrations

    private List<String> migration(int version) {
        String text = dialect == Dialect.MYSQL ? "MEDIUMTEXT" : "TEXT";
        return switch (version) {
            case 1 -> List.of("CREATE TABLE IF NOT EXISTS " + table + " ("
                    + "uuid VARCHAR(36) NOT NULL PRIMARY KEY,"
                    + "name VARCHAR(16) NOT NULL,"
                    + "data " + text + " NOT NULL,"
                    + "updated_at BIGINT NOT NULL)");
            case 2 -> {
                List<String> l = new ArrayList<>();
                for (String col : LB_COLUMNS) {
                    l.add("ALTER TABLE " + table + " ADD COLUMN " + col + " DOUBLE NOT NULL DEFAULT 0");
                    l.add("CREATE INDEX idx_" + table + "_" + col + " ON " + table + " (" + col + ")");
                }
                yield l;
            }
            default -> null;
        };
    }

    /** Applies pending schema migrations, tracked in {@code <prefix>schema}. */
    public void migrate() throws SQLException {
        String schemaTable = table.replace("players", "schema");
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS " + schemaTable + " (version INT NOT NULL PRIMARY KEY, applied_at BIGINT NOT NULL)");
            int current = 0;
            try (ResultSet rs = st.executeQuery("SELECT MAX(version) FROM " + schemaTable)) {
                if (rs.next()) current = rs.getInt(1);
            }
            for (int v = current + 1; ; v++) {
                List<String> stmts = migration(v);
                if (stmts == null) break;
                boolean auto = c.getAutoCommit();
                c.setAutoCommit(false);
                try {
                    for (String s : stmts) st.executeUpdate(s);
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + schemaTable + " (version, applied_at) VALUES (?, ?)")) {
                        ps.setInt(1, v);
                        ps.setLong(2, System.currentTimeMillis());
                        ps.executeUpdate();
                    }
                    c.commit();
                    log.info("Applied database migration v" + v);
                } catch (SQLException e) {
                    c.rollback();
                    throw new SQLException("Migration v" + v + " failed", e);
                } finally {
                    c.setAutoCommit(auto);
                }
            }
        }
    }

    // ---------------------------------------------------------------- players

    public Optional<String> load(UUID uuid) throws SQLException {
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT data FROM " + table + " WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.ofNullable(rs.getString(1)) : Optional.empty();
            }
        }
    }

    public Optional<UUID> findByName(String name) throws SQLException {
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT uuid FROM " + table + " WHERE LOWER(name) = LOWER(?) ORDER BY updated_at DESC LIMIT 1")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(UUID.fromString(rs.getString(1))) : Optional.empty();
            }
        }
    }

    public void saveBatch(List<SaveRecord> records) throws SQLException {
        if (records.isEmpty()) return;
        StringBuilder cols = new StringBuilder("uuid, name, data, updated_at");
        StringBuilder qs = new StringBuilder("?, ?, ?, ?");
        StringBuilder upd = new StringBuilder();
        String ref = dialect == Dialect.MYSQL ? "VALUES(%s)" : "excluded.%s";
        for (String col : LB_COLUMNS) { cols.append(", ").append(col); qs.append(", ?"); }
        String[] all = new String[4 + LB_COLUMNS.length];
        all[0] = "name"; all[1] = "data"; all[2] = "updated_at";
        System.arraycopy(LB_COLUMNS, 0, all, 3, LB_COLUMNS.length);
        for (int i = 0; i < 3 + LB_COLUMNS.length; i++) {
            if (!upd.isEmpty()) upd.append(", ");
            upd.append(all[i]).append(" = ").append(String.format(ref, all[i]));
        }
        String sql = "INSERT INTO " + table + " (" + cols + ") VALUES (" + qs + ") "
                + (dialect == Dialect.MYSQL ? "ON DUPLICATE KEY UPDATE " : "ON CONFLICT(uuid) DO UPDATE SET ") + upd;
        try (Connection c = ds.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                for (SaveRecord r : records) {
                    ps.setString(1, r.uuid().toString());
                    ps.setString(2, r.name());
                    ps.setString(3, r.json());
                    ps.setLong(4, r.updatedAt());
                    for (int i = 0; i < LB_COLUMNS.length; i++) {
                        double s = i < r.scores().length ? r.scores()[i] : 0;
                        ps.setDouble(5 + i, Double.isFinite(s) ? s : 0);
                    }
                    ps.addBatch();
                }
                ps.executeBatch();
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        }
    }

    public void delete(UUID uuid) throws SQLException {
        try (Connection c = ds.getConnection(); PreparedStatement ps = c.prepareStatement("DELETE FROM " + table + " WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            ps.executeUpdate();
        }
    }

    public List<Row> top(int columnIndex, int limit) throws SQLException {
        String col = LB_COLUMNS[columnIndex];
        List<Row> out = new ArrayList<>();
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT uuid, name, " + col + " FROM " + table
                     + " WHERE " + col + " > 0 ORDER BY " + col + " DESC LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(new Row(rs.getString(1), rs.getString(2), rs.getDouble(3)));
            }
        }
        return out;
    }

    @Override
    public void close() {
        ds.close();
    }
}
