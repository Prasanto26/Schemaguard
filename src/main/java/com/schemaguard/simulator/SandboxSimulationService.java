package com.schemaguard.simulator;

import com.schemaguard.dto.SimulationMetrics;
import com.schemaguard.parser.StatementSplitter;
import org.springframework.stereotype.Service;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

@Service
public class SandboxSimulationService {

    /** The migration itself failed inside the sandbox. */
    public static class MigrationFailedException extends RuntimeException {
        public MigrationFailedException(String message) {
            super(message);
        }
    }

    private final SyntheticDataSeeder seeder;
    private final VirtualThreadLoadGenerator loadGenerator;
    private final PostgresLockTelemetry telemetry;

    public SandboxSimulationService(SyntheticDataSeeder seeder,
                                    VirtualThreadLoadGenerator loadGenerator,
                                    PostgresLockTelemetry telemetry) {
        this.seeder = seeder;
        this.loadGenerator = loadGenerator;
        this.telemetry = telemetry;
    }

    public SimulationMetrics simulate(String baselineSchemaSql, String table, int rows, String migrationSql) {
        // try-with-resources removes the container, even after an error
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
                .withUrlParam("reWriteBatchedInserts", "true")) {
            postgres.start();
            String url = postgres.getJdbcUrl();
            String user = postgres.getUsername();
            String password = postgres.getPassword();

            try (Connection migration = DriverManager.getConnection(url, user, password);
                 Statement statement = migration.createStatement()) {
                prepare(migration, statement, baselineSchemaSql, table, rows);
                int migrationPid = backendPid(statement);
                statement.execute("SET statement_timeout = '60s'");

                long executionMs;
                PostgresLockTelemetry.LockReport report;
                try (var load = loadGenerator.start(url, user, password, table)) {
                    Thread.sleep(500); // let the traffic warm up
                    var monitor = telemetry.start(url, user, password, table, migrationPid);
                    try {
                        executionMs = runMigration(statement, migrationSql);
                        Thread.sleep(100);
                    } finally {
                        report = monitor.stop();
                    }
                }
                return new SimulationMetrics(rows, executionMs, report.maxLockWaitMs(),
                        report.blockedQueries(), report.lockType());
            } catch (SQLException e) {
                throw new IllegalStateException("Sandbox failed: " + e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Simulation was interrupted", e);
            }
        }
    }

    private void prepare(Connection connection, Statement statement,
                         String baselineSchemaSql, String table, int rows) {
        try {
            statement.execute(baselineSchemaSql);
            seeder.seed(connection, table, rows);
        } catch (SQLException e) {
            throw new IllegalArgumentException("Could not set up the table: " + e.getMessage(), e);
        }
    }

    private static int backendPid(Statement statement) throws SQLException {
        try (ResultSet result = statement.executeQuery("SELECT pg_backend_pid()")) {
            result.next();
            return result.getInt(1);
        }
    }

    /** One statement at a time, because CONCURRENTLY cannot run inside a transaction. */
    private static long runMigration(Statement statement, String migrationSql) {
        long start = System.nanoTime();
        try {
            for (String sql : StatementSplitter.split(migrationSql)) {
                statement.execute(sql);
            }
        } catch (SQLException e) {
            throw new MigrationFailedException(e.getMessage());
        }
        return (System.nanoTime() - start) / 1_000_000;
    }
}