package com.schemaguard.simulator;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Fills one table with dummy rows. Foreign keys and strict CHECK constraints are not supported. */
@Component
public class SyntheticDataSeeder {

    private static final int BATCH_SIZE = 1_000;

    private record Column(String name, String type, int maxLength, int precision, int scale) {
    }

    public void seed(Connection connection, String table, int rows) throws SQLException {
        // The name is placed inside SQL text, so only plain names are allowed
        if (table == null || !table.matches("[A-Za-z_]\\w*")) {
            throw new IllegalArgumentException("Invalid table name: " + table);
        }
        List<Column> columns = columnsToFill(connection, table.toLowerCase(Locale.ROOT));
        String sql = columns.isEmpty()
                ? "INSERT INTO " + table + " DEFAULT VALUES"
                : "INSERT INTO %s (%s) VALUES (%s)".formatted(
                        table,
                        String.join(", ", columns.stream().map(c -> "\"" + c.name() + "\"").toList()),
                        String.join(", ", Collections.nCopies(columns.size(), "?")));

        connection.setAutoCommit(false);
        try (PreparedStatement insert = connection.prepareStatement(sql)) {
            for (int row = 1; row <= rows; row++) {
                for (int i = 0; i < columns.size(); i++) {
                    insert.setObject(i + 1, value(columns.get(i), row));
                }
                insert.addBatch();
                if (row % BATCH_SIZE == 0 || row == rows) insert.executeBatch();
            }
            connection.commit();
        }
        connection.setAutoCommit(true);
        // Refresh the planner's statistics after the bulk load
        try (Statement statement = connection.createStatement()) {
            statement.execute("ANALYZE " + table);
        }
    }

    /** Columns the database will not fill by itself. */
    private List<Column> columnsToFill(Connection connection, String table) throws SQLException {
        String sql = """
                SELECT column_name, data_type, character_maximum_length,
                       numeric_precision, numeric_scale, is_nullable,
                       column_default, is_identity, is_generated
                  FROM information_schema.columns
                 WHERE table_schema = current_schema() AND table_name = ?
                 ORDER BY ordinal_position""";
        List<Column> columns = new ArrayList<>();
        boolean found = false;
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setString(1, table);
            try (ResultSet result = query.executeQuery()) {
                while (result.next()) {
                    found = true;
                    boolean automatic = result.getString("column_default") != null
                            || "YES".equals(result.getString("is_identity"))
                            || "ALWAYS".equals(result.getString("is_generated"));
                    if (automatic) continue;
                    Column column = new Column(
                            result.getString("column_name"),
                            result.getString("data_type"),
                            result.getInt("character_maximum_length"),
                            result.getInt("numeric_precision"),
                            result.getInt("numeric_scale"));
                    if (isSupported(column.type())) {
                        columns.add(column);
                    } else if ("NO".equals(result.getString("is_nullable"))) {
                        throw new IllegalArgumentException(
                                "Cannot generate data for required column " + column.name()
                                        + " of type " + column.type());
                    }
                }
            }
        }
        if (!found) throw new IllegalArgumentException("Table not found: " + table);
        return columns;
    }

    private static boolean isSupported(String type) {
        return switch (type) {
            case "smallint", "integer", "bigint", "numeric", "real", "double precision",
                 "character", "character varying", "text", "boolean", "uuid", "date",
                 "timestamp without time zone", "timestamp with time zone" -> true;
            default -> false;
        };
    }

    private static Object value(Column column, int row) {
        return switch (column.type()) {
            case "smallint" -> (short) (row % 32_000);
            case "integer" -> row;
            case "bigint" -> (long) row;
            case "numeric" -> numeric(column, row);
            case "real", "double precision" -> row % 1_000 + 0.5;
            case "boolean" -> row % 2 == 0;
            case "uuid" -> UUID.randomUUID();
            case "date" -> Date.valueOf(LocalDate.now().minusDays(row % 365));
            case "timestamp without time zone" -> LocalDateTime.now().minusSeconds(row);
            case "timestamp with time zone" -> OffsetDateTime.now().minusSeconds(row);
            default -> text(column, row);
        };
    }

    /** Stays within the digits the column allows before the decimal point. */
    private static BigDecimal numeric(Column column, int row) {
        int digits = column.precision() == 0 ? 6 : Math.min(6, column.precision() - column.scale());
        long limit = (long) Math.pow(10, Math.max(0, digits));
        return BigDecimal.valueOf(row % limit);
    }

    /** Keeps the end of the number so short columns still get varied values. */
    private static String text(Column column, int row) {
        String value = "v" + row;
        int max = column.maxLength();
        return max > 0 && value.length() > max ? value.substring(value.length() - max) : value;
    }
}