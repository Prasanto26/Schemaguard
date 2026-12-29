package com.schemaguard.simulator;

import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Every 10 ms, records which application queries the migration is blocking. */
@Component
public class PostgresLockTelemetry {

    public record LockReport(long maxLockWaitMs, int blockedQueries, String lockType) {
    }

    // Weakest to strongest
    private static final List<String> MODES = List.of(
            "AccessShareLock", "RowShareLock", "RowExclusiveLock", "ShareUpdateExclusiveLock",
            "ShareLock", "ShareRowExclusiveLock", "ExclusiveLock", "AccessExclusiveLock");

    // Only waits caused by the migration count, not users waiting for each other
    private static final String BLOCKED_SQL = """
            SELECT l.pid, l.waitstart,
                   coalesce(extract(epoch FROM clock_timestamp() - l.waitstart) * 1000, 0) AS wait_ms
              FROM pg_locks l
              JOIN pg_stat_activity a ON a.pid = l.pid
             WHERE NOT l.granted
               AND a.application_name = ?
               AND ? = ANY (pg_blocking_pids(l.pid))""";

    private static final String MODE_SQL = """
            SELECT mode FROM pg_locks
             WHERE pid = ? AND locktype = 'relation' AND relation = to_regclass(?)""";

    public static final class Monitor {
        private final Set<String> blocked = new HashSet<>();
        private volatile boolean running = true;
        private long maxWaitMs;
        private String lockType = "NONE";
        private SQLException failure;
        private Thread thread;

        public LockReport stop() throws SQLException, InterruptedException {
            running = false;
            thread.join();
            if (failure != null) throw failure;
            return new LockReport(maxWaitMs, blocked.size(), lockType);
        }
    }

    public Monitor start(String url, String user, String password, String table, int migrationPid)
            throws SQLException {
        Connection connection = DriverManager.getConnection(url, user, password);
        Monitor monitor = new Monitor();
        monitor.thread = Thread.ofVirtual().start(() -> {
            try (connection;
                 PreparedStatement blockedQuery = connection.prepareStatement(BLOCKED_SQL);
                 PreparedStatement modeQuery = connection.prepareStatement(MODE_SQL)) {
                blockedQuery.setString(1, VirtualThreadLoadGenerator.APPLICATION_NAME);
                blockedQuery.setInt(2, migrationPid);
                modeQuery.setInt(1, migrationPid);
                modeQuery.setString(2, table);
                while (monitor.running) {
                    poll(monitor, blockedQuery, modeQuery);
                    Thread.sleep(10);
                }
            } catch (SQLException e) {
                monitor.failure = e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        return monitor;
    }

    private void poll(Monitor monitor, PreparedStatement blockedQuery, PreparedStatement modeQuery)
            throws SQLException {
        boolean anyBlocked = false;
        try (ResultSet result = blockedQuery.executeQuery()) {
            while (result.next()) {
                anyBlocked = true;
                monitor.blocked.add(result.getInt("pid") + "@" + result.getString("waitstart"));
                monitor.maxWaitMs = Math.max(monitor.maxWaitMs, result.getLong("wait_ms"));
            }
        }
        if (!anyBlocked) return;
        try (ResultSet result = modeQuery.executeQuery()) {
            while (result.next()) {
                String mode = result.getString("mode");
                if (MODES.indexOf(mode) > MODES.indexOf(monitor.lockType)) monitor.lockType = mode;
            }
        }
    }
}