package com.schemaguard.simulator;

import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

/** Acts like a busy application: many users reading and writing one table. */
@Component
public class VirtualThreadLoadGenerator {

    public static final String APPLICATION_NAME = "schemaguard-load";
    private static final int WORKERS = 25;

    /** Traffic that keeps running until close() is called. */
    public static final class Load implements AutoCloseable {
        private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        private volatile boolean running = true;

        @Override
        public void close() {
            running = false;
            executor.close(); // waits for every worker to finish
        }
    }

    private record Queries(String select, String insert, String update, int pages) {
    }

    public Load start(String url, String user, String password, String table) throws SQLException {
        Queries queries;
        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            queries = buildQueries(connection, table);
        }
        Load load = new Load();
        Properties properties = new Properties();
        properties.setProperty("user", user);
        properties.setProperty("password", password);
        properties.setProperty("ApplicationName", APPLICATION_NAME);
        for (int i = 0; i < WORKERS; i++) {
            load.executor.submit(() -> work(load, url, properties, queries));
        }
        return load;
    }

    private void work(Load load, String url, Properties properties, Queries queries) {
        try (Connection connection = DriverManager.getConnection(url, properties)) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET statement_timeout = '30s'");
            }
            while (load.running) {
                runOne(connection, queries);
                Thread.sleep(5);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Load worker could not connect", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void runOne(Connection connection, Queries queries) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int choice = random.nextInt(3);
        String sql = choice == 0 ? queries.select() : choice == 1 ? queries.insert() : queries.update();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            if (choice != 0 && sql.contains("?")) {
                // ctid is a row's physical position: (page,row)
                statement.setString(1, "(" + random.nextInt(queries.pages()) + "," + random.nextInt(1, 40) + ")");
            }
            statement.execute();
        } catch (SQLException e) {
            // Expected at times, for example after the migration drops a column
        }
    }

    private Queries buildQueries(Connection connection, String table) throws SQLException {
        List<String> columns = new ArrayList<>();
        String columnSql = """
                SELECT column_name FROM information_schema.columns
                 WHERE table_schema = current_schema() AND table_name = lower(?)
                   AND column_default IS NULL AND is_identity = 'NO' AND is_generated = 'NEVER'
                 ORDER BY ordinal_position""";
        try (PreparedStatement statement = connection.prepareStatement(columnSql)) {
            statement.setString(1, table);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) columns.add("\"" + result.getString(1) + "\"");
            }
        }
        int pages = 1;
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT relpages FROM pg_class WHERE oid = to_regclass(?)")) {
            statement.setString(1, table);
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) pages = Math.max(1, result.getInt(1));
            }
        }

        String select = "SELECT * FROM " + table + " LIMIT 10";
        if (columns.isEmpty()) {
            String insert = "INSERT INTO " + table + " DEFAULT VALUES";
            return new Queries(select, insert, select, pages);
        }
        String list = String.join(", ", columns);
        String insert = "INSERT INTO %1$s (%2$s) SELECT %2$s FROM %1$s WHERE ctid = ?::tid".formatted(table, list);
        String update = "UPDATE %1$s SET %2$s = %2$s WHERE ctid = ?::tid".formatted(table, columns.get(0));
        return new Queries(select, insert, update, pages);
    }
}