package com.sitakoecoguard.database;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite WAL persistence for SitakoEcoGuard snapshots, spike alerts, and money supply history.
 */
public final class EcoDatabase {

    public record AlertRow(
            long id,
            long timestamp,
            UUID playerUuid,
            String playerName,
            double deltaAmount,
            int windowMinutes,
            double newBalance,
            String severity,
            String reason
    ) {}

    public record EarnerRow(
            UUID playerUuid,
            String playerName,
            double startBalance,
            double endBalance,
            double netGain
    ) {}

    public record SupplyRow(long timestamp, double totalSupply, int trackedPlayers) {}

    private final File dbFile;
    private final Logger logger;
    private final Object lock = new Object();
    private Connection connection;

    public EcoDatabase(File dbFile, Logger logger) {
        this.dbFile = dbFile;
        this.logger = logger != null ? logger : Logger.getLogger("SitakoEcoGuard");
    }

    public void init() throws SQLException {
        File parent = dbFile.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite JDBC driver not found", e);
        }
        synchronized (lock) {
            connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL;");
                st.execute("PRAGMA synchronous=NORMAL;");
                st.execute("PRAGMA busy_timeout=5000;");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS eco_snapshots (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            timestamp INTEGER NOT NULL,
                            player_uuid TEXT NOT NULL,
                            player_name TEXT NOT NULL,
                            balance REAL NOT NULL
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_snap_time ON eco_snapshots(timestamp DESC);");
                st.execute("CREATE INDEX IF NOT EXISTS idx_snap_player ON eco_snapshots(player_uuid, timestamp DESC);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS eco_alerts (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            timestamp INTEGER NOT NULL,
                            player_uuid TEXT NOT NULL,
                            player_name TEXT NOT NULL,
                            delta_amount REAL NOT NULL,
                            window_minutes INTEGER NOT NULL,
                            new_balance REAL NOT NULL,
                            severity TEXT NOT NULL,
                            reason TEXT NOT NULL
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_alert_time ON eco_alerts(timestamp DESC);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS supply_history (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            timestamp INTEGER NOT NULL,
                            total_supply REAL NOT NULL,
                            tracked_players INTEGER NOT NULL
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_supply_time ON supply_history(timestamp DESC);");
            }
        }
    }

    public void close() {
        synchronized (lock) {
            if (connection != null) {
                try { connection.close(); } catch (SQLException ignored) {}
                connection = null;
            }
        }
    }

    public void recordSnapshot(long timestamp, UUID uuid, String name, double balance) {
        synchronized (lock) {
            if (connection == null) return;
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO eco_snapshots(timestamp, player_uuid, player_name, balance) VALUES(?,?,?,?)")) {
                ps.setLong(1, timestamp);
                ps.setString(2, uuid.toString());
                ps.setString(3, name);
                ps.setDouble(4, balance);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed recording balance snapshot", e);
            }
        }
    }

    public void recordAlert(long timestamp, UUID uuid, String name, double delta, int windowMinutes,
                            double newBalance, String severity, String reason) {
        synchronized (lock) {
            if (connection == null) return;
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO eco_alerts(timestamp, player_uuid, player_name, delta_amount, window_minutes, new_balance, severity, reason) "
                            + "VALUES(?,?,?,?,?,?,?,?)")) {
                ps.setLong(1, timestamp);
                ps.setString(2, uuid.toString());
                ps.setString(3, name);
                ps.setDouble(4, delta);
                ps.setInt(5, windowMinutes);
                ps.setDouble(6, newBalance);
                ps.setString(7, severity);
                ps.setString(8, reason);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed recording eco alert", e);
            }
        }
    }

    public void recordSupply(long timestamp, double totalSupply, int trackedPlayers) {
        synchronized (lock) {
            if (connection == null) return;
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO supply_history(timestamp, total_supply, tracked_players) VALUES(?,?,?)")) {
                ps.setLong(1, timestamp);
                ps.setDouble(2, totalSupply);
                ps.setInt(3, trackedPlayers);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed recording supply snapshot", e);
            }
        }
    }

    public void pruneSnapshotsOlderThan(long cutoffMillis) {
        synchronized (lock) {
            if (connection == null) return;
            try (PreparedStatement ps = connection.prepareStatement("DELETE FROM eco_snapshots WHERE timestamp < ?")) {
                ps.setLong(1, cutoffMillis);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed pruning old eco snapshots", e);
            }
        }
    }

    public List<AlertRow> getRecentAlerts(int limit) {
        List<AlertRow> out = new ArrayList<>();
        synchronized (lock) {
            if (connection == null) return out;
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT id, timestamp, player_uuid, player_name, delta_amount, window_minutes, new_balance, severity, reason "
                            + "FROM eco_alerts ORDER BY id DESC LIMIT ?")) {
                ps.setInt(1, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new AlertRow(
                                rs.getLong(1),
                                rs.getLong(2),
                                UUID.fromString(rs.getString(3)),
                                rs.getString(4),
                                rs.getDouble(5),
                                rs.getInt(6),
                                rs.getDouble(7),
                                rs.getString(8),
                                rs.getString(9)
                        ));
                    }
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed reading eco alerts", e);
            }
        }
        return out;
    }

    public List<AlertRow> getPlayerAlerts(String playerName, int limit) {
        List<AlertRow> out = new ArrayList<>();
        synchronized (lock) {
            if (connection == null) return out;
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT id, timestamp, player_uuid, player_name, delta_amount, window_minutes, new_balance, severity, reason "
                            + "FROM eco_alerts WHERE LOWER(player_name) = LOWER(?) ORDER BY id DESC LIMIT ?")) {
                ps.setString(1, playerName);
                ps.setInt(2, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new AlertRow(
                                rs.getLong(1), rs.getLong(2), UUID.fromString(rs.getString(3)),
                                rs.getString(4), rs.getDouble(5), rs.getInt(6),
                                rs.getDouble(7), rs.getString(8), rs.getString(9)
                        ));
                    }
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed reading player eco alerts", e);
            }
        }
        return out;
    }

    public List<EarnerRow> getTopEarners(long sinceMillis, int limit) {
        List<EarnerRow> out = new ArrayList<>();
        synchronized (lock) {
            if (connection == null) return out;
            String sql = """
                    SELECT
                        s_end.player_uuid,
                        s_end.player_name,
                        s_start.balance AS start_bal,
                        s_end.balance AS end_bal,
                        (s_end.balance - s_start.balance) AS net_gain
                    FROM (
                        SELECT player_uuid, MIN(id) AS min_id, MAX(id) AS max_id
                        FROM eco_snapshots
                        WHERE timestamp >= ?
                        GROUP BY player_uuid
                        HAVING COUNT(*) >= 2
                    ) grp
                    JOIN eco_snapshots s_start ON s_start.id = grp.min_id
                    JOIN eco_snapshots s_end   ON s_end.id = grp.max_id
                    WHERE (s_end.balance - s_start.balance) > 0
                    ORDER BY net_gain DESC
                    LIMIT ?
                    """;
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, sinceMillis);
                ps.setInt(2, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new EarnerRow(
                                UUID.fromString(rs.getString(1)),
                                rs.getString(2),
                                rs.getDouble(3),
                                rs.getDouble(4),
                                rs.getDouble(5)
                        ));
                    }
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed querying top earners", e);
            }
        }
        return out;
    }

    public SupplyRow getLatestSupply() {
        synchronized (lock) {
            if (connection == null) return null;
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT timestamp, total_supply, tracked_players FROM supply_history ORDER BY id DESC LIMIT 1");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new SupplyRow(rs.getLong(1), rs.getDouble(2), rs.getInt(3));
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed querying latest supply", e);
            }
        }
        return null;
    }

    public SupplyRow getOldestSupplySince(long sinceMillis) {
        synchronized (lock) {
            if (connection == null) return null;
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT timestamp, total_supply, tracked_players FROM supply_history WHERE timestamp >= ? ORDER BY id ASC LIMIT 1")) {
                ps.setLong(1, sinceMillis);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return new SupplyRow(rs.getLong(1), rs.getDouble(2), rs.getInt(3));
                    }
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed querying historical supply", e);
            }
        }
        return null;
    }
}
