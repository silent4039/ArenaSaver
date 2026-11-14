package me.silent.arenasaver.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import me.silent.arenasaver.ArenaSaverPlugin;
import me.silent.arenasaver.arena.Arena;
import me.silent.arenasaver.arena.Cuboid;
import me.silent.arenasaver.arena.ZoneFlags;
import me.silent.arenasaver.config.PluginConfig;
import me.silent.arenasaver.util.Util;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * All SQL runs on a dedicated single thread so the main thread never waits on the database
 * and writes always happen in order.
 */
public final class Database {

    private final ArenaSaverPlugin plugin;
    private HikariDataSource dataSource;
    private ExecutorService executor;
    private String arenas;
    private String zones;
    private String snapshots;

    public Database(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    public void connect() throws SQLException {
        PluginConfig cfg = plugin.cfg();
        String p = cfg.tablePrefix();
        arenas = p + "arenas";
        zones = p + "zones";
        snapshots = p + "snapshots";

        HikariConfig hc = new HikariConfig();
        hc.setPoolName("ArenaSaver-Pool");
        boolean mysql = cfg.mysql();
        if (mysql) {
            String driver = loadDriver("com.mysql.cj.jdbc.Driver", "org.mariadb.jdbc.Driver");
            if (driver != null) hc.setDriverClassName(driver);
            hc.setJdbcUrl("jdbc:mysql://" + cfg.mysqlHost() + ":" + cfg.mysqlPort() + "/" + cfg.mysqlDatabase()
                    + "?useSSL=" + cfg.mysqlSsl() + "&allowPublicKeyRetrieval=true&characterEncoding=utf8&rewriteBatchedStatements=true");
            hc.setUsername(cfg.mysqlUser());
            hc.setPassword(cfg.mysqlPassword());
            hc.setMaximumPoolSize(cfg.mysqlPoolSize());
        } else {
            String driver = loadDriver("org.sqlite.JDBC");
            if (driver != null) hc.setDriverClassName(driver);
            File file = new File(plugin.getDataFolder(), cfg.sqliteFile());
            //noinspection ResultOfMethodCallIgnored
            file.getParentFile().mkdirs();
            hc.setJdbcUrl("jdbc:sqlite:" + file.getAbsolutePath());
            hc.setMaximumPoolSize(1);
            hc.setConnectionInitSql("PRAGMA busy_timeout = 10000");
        }
        hc.setConnectionTimeout(15_000);
        dataSource = new HikariDataSource(hc);

        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ArenaSaver-Database");
            t.setDaemon(true);
            return t;
        });

        String blob = mysql ? "LONGBLOB" : "BLOB";
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            if (!mysql) st.execute("PRAGMA journal_mode = WAL");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS " + arenas + " ("
                    + "name VARCHAR(64) NOT NULL PRIMARY KEY,"
                    + "world VARCHAR(128) NOT NULL,"
                    + "auto_reset INTEGER NOT NULL,"
                    + "interval_seconds INTEGER NOT NULL,"
                    + "last_reset BIGINT NOT NULL,"
                    + "snapshot_time BIGINT NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS " + zones + " ("
                    + "arena VARCHAR(64) NOT NULL,"
                    + "zone_index INTEGER NOT NULL,"
                    + "has_bounds INTEGER NOT NULL,"
                    + "min_x INTEGER NOT NULL, min_z INTEGER NOT NULL,"
                    + "max_x INTEGER NOT NULL, max_z INTEGER NOT NULL,"
                    + "allow_pvp INTEGER NOT NULL,"
                    + "swords_only INTEGER NOT NULL,"
                    + "allow_place INTEGER NOT NULL,"
                    + "allow_break INTEGER NOT NULL,"
                    + "auto_restore INTEGER NOT NULL,"
                    + "PRIMARY KEY (arena, zone_index))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS " + snapshots + " ("
                    + "arena VARCHAR(64) NOT NULL,"
                    + "chunk_x INTEGER NOT NULL,"
                    + "chunk_z INTEGER NOT NULL,"
                    + "data " + blob + " NOT NULL,"
                    + "PRIMARY KEY (arena, chunk_x, chunk_z))");
        }
        plugin.getLogger().info("Connected to " + (mysql ? "MySQL" : "SQLite") + " database.");
    }

    private String loadDriver(String... classNames) {
        for (String name : classNames) {
            try {
                Class.forName(name);
                return name;
            } catch (ClassNotFoundException ignored) {
            }
        }
        return null;
    }

    public void close() {
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                    plugin.getLogger().warning("Database queue did not finish in time.");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (dataSource != null) dataSource.close();
    }

    private interface SqlTask<T> {
        T run(Connection c) throws Exception;
    }

    private <T> CompletableFuture<T> async(SqlTask<T> task) {
        return CompletableFuture.supplyAsync(() -> {
            try (Connection c = dataSource.getConnection()) {
                return task.run(c);
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }, executor);
    }

    // ------------------------------------------------------------------ arenas

    public CompletableFuture<List<Arena>> loadArenas() {
        return async(c -> {
            List<Arena> list = new ArrayList<>();
            Map<String, Arena> byName = new HashMap<>();
            ZoneFlags[] defaults = plugin.cfg().defaultFlags();
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + arenas); ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Arena a = new Arena(rs.getString("name"), rs.getString("world"), defaults,
                            rs.getInt("auto_reset") != 0, rs.getInt("interval_seconds"));
                    a.lastReset(rs.getLong("last_reset"));
                    a.snapshotTime(rs.getLong("snapshot_time"));
                    list.add(a);
                    byName.put(a.name(), a);
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + zones); ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Arena a = byName.get(rs.getString("arena"));
                    int i = rs.getInt("zone_index");
                    if (a == null || i < 0 || i >= Arena.ZONES) continue;
                    if (rs.getInt("has_bounds") != 0) {
                        a.zone(i, new Cuboid(rs.getInt("min_x"), rs.getInt("min_z"), rs.getInt("max_x"), rs.getInt("max_z")));
                    }
                    ZoneFlags f = a.flags(i);
                    f.set(me.silent.arenasaver.arena.ZoneFlag.PVP, rs.getInt("allow_pvp") != 0);
                    f.set(me.silent.arenasaver.arena.ZoneFlag.SWORDS_ONLY, rs.getInt("swords_only") != 0);
                    f.set(me.silent.arenasaver.arena.ZoneFlag.PLACE, rs.getInt("allow_place") != 0);
                    f.set(me.silent.arenasaver.arena.ZoneFlag.BREAK, rs.getInt("allow_break") != 0);
                    f.set(me.silent.arenasaver.arena.ZoneFlag.RESET, rs.getInt("auto_restore") != 0);
                }
            }
            return list;
        });
    }

    /** Pass a copy ({@link Arena#copy()}) — this runs off the main thread. */
    public CompletableFuture<Void> saveArena(Arena a) {
        return async(c -> {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("REPLACE INTO " + arenas
                        + " (name, world, auto_reset, interval_seconds, last_reset, snapshot_time) VALUES (?,?,?,?,?,?)")) {
                    ps.setString(1, a.name());
                    ps.setString(2, a.world());
                    ps.setInt(3, a.autoReset() ? 1 : 0);
                    ps.setInt(4, a.intervalSeconds());
                    ps.setLong(5, a.lastReset());
                    ps.setLong(6, a.snapshotTime());
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("REPLACE INTO " + zones
                        + " (arena, zone_index, has_bounds, min_x, min_z, max_x, max_z, allow_pvp, swords_only, allow_place, allow_break, auto_restore)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {
                    for (int i = 0; i < Arena.ZONES; i++) {
                        Cuboid z = a.zone(i);
                        ZoneFlags f = a.flags(i);
                        ps.setString(1, a.name());
                        ps.setInt(2, i);
                        ps.setInt(3, z == null ? 0 : 1);
                        ps.setInt(4, z == null ? 0 : z.minX());
                        ps.setInt(5, z == null ? 0 : z.minZ());
                        ps.setInt(6, z == null ? 0 : z.maxX());
                        ps.setInt(7, z == null ? 0 : z.maxZ());
                        ps.setInt(8, f.pvp() ? 1 : 0);
                        ps.setInt(9, f.swordsOnly() ? 1 : 0);
                        ps.setInt(10, f.place() ? 1 : 0);
                        ps.setInt(11, f.breakBlocks() ? 1 : 0);
                        ps.setInt(12, f.reset() ? 1 : 0);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
            return null;
        });
    }

    public CompletableFuture<Void> deleteArena(String name) {
        return async(c -> {
            for (String table : new String[]{arenas, zones, snapshots}) {
                String col = table.equals(arenas) ? "name" : "arena";
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + table + " WHERE " + col + " = ?")) {
                    ps.setString(1, name);
                    ps.executeUpdate();
                }
            }
            return null;
        });
    }

    public CompletableFuture<Void> updateLastReset(String name, long time) {
        return async(c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + arenas + " SET last_reset = ? WHERE name = ?")) {
                ps.setLong(1, time);
                ps.setString(2, name);
                ps.executeUpdate();
            }
            return null;
        });
    }

    // ------------------------------------------------------------------ snapshots

    /** Replaces the whole snapshot of an arena in one transaction. */
    public CompletableFuture<Void> saveSnapshot(String name, Map<Long, byte[]> chunks, long time) {
        return async(c -> {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + snapshots + " WHERE arena = ?")) {
                    ps.setString(1, name);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + snapshots
                        + " (arena, chunk_x, chunk_z, data) VALUES (?,?,?,?)")) {
                    int n = 0;
                    for (Map.Entry<Long, byte[]> e : chunks.entrySet()) {
                        ps.setString(1, name);
                        ps.setInt(2, Util.chunkX(e.getKey()));
                        ps.setInt(3, Util.chunkZ(e.getKey()));
                        ps.setBytes(4, e.getValue());
                        ps.addBatch();
                        if (++n % 32 == 0) ps.executeBatch();
                    }
                    ps.executeBatch();
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE " + arenas + " SET snapshot_time = ? WHERE name = ?")) {
                    ps.setLong(1, time);
                    ps.setString(2, name);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
            return null;
        });
    }

    public CompletableFuture<Map<Long, byte[]>> loadSnapshot(String name) {
        return async(c -> {
            Map<Long, byte[]> map = new HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT chunk_x, chunk_z, data FROM " + snapshots + " WHERE arena = ?")) {
                ps.setString(1, name);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        map.put(Util.chunkKey(rs.getInt("chunk_x"), rs.getInt("chunk_z")), rs.getBytes("data"));
                    }
                }
            }
            return map;
        });
    }
}
