package com.schemaguard.parser;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/** Builds safer SQL. Multi-step output is a plan to review, not a script to run in one go. */
@Component
public class SafeSqlRewriter {

    private static final Pattern INDEX_KEYWORD = Pattern.compile("(?i)\\bINDEX\\b");

    public String concurrentIndex(String sql) {
        return INDEX_KEYWORD.matcher(sql).replaceFirst("INDEX CONCURRENTLY") + ";";
    }

    public String dropColumn(String table, String column) {
        return """
                -- Release 1: allow the application to stop writing the column
                ALTER TABLE %1$s ALTER COLUMN %2$s DROP NOT NULL;
                -- Release 2: deploy application code that no longer reads or writes it
                -- Release 3: drop it, giving up quickly if the lock is busy
                SET lock_timeout = '2s';
                ALTER TABLE %1$s DROP COLUMN %2$s;""".formatted(table, column);
    }

    public String addColumnInSteps(String table, String column, String type,
                                   String defaultSql, boolean notNull) {
        StringBuilder sql = new StringBuilder("""
                ALTER TABLE %s ADD COLUMN %s %s;
                """.formatted(table, column, type));
        if (defaultSql != null) {
            sql.append("-- Applies to new rows only, so no table rewrite\n");
            sql.append("ALTER TABLE %s ALTER COLUMN %s SET DEFAULT %s;\n"
                    .formatted(table, column, defaultSql));
        }
        String value = defaultSql != null ? defaultSql : "<backfill_value>";
        sql.append("-- Repeat until 0 rows are updated, committing each batch (assumes an id column)\n");
        sql.append("""
                UPDATE %1$s SET %2$s = %3$s
                 WHERE id IN (SELECT id FROM %1$s WHERE %2$s IS NULL LIMIT 5000);""".formatted(table, column, value));
        if (notNull) {
            String constraint = identifier(table) + "_" + identifier(column) + "_not_null";
            sql.append("""

                    -- First make sure the application always writes this column
                    ALTER TABLE %1$s ADD CONSTRAINT %3$s CHECK (%2$s IS NOT NULL) NOT VALID;
                    ALTER TABLE %1$s VALIDATE CONSTRAINT %3$s;
                    ALTER TABLE %1$s ALTER COLUMN %2$s SET NOT NULL;
                    ALTER TABLE %1$s DROP CONSTRAINT %3$s;""".formatted(table, column, constraint));
        }
        return sql.toString();
    }

    public String changeType(String table, String column, String type) {
        String newColumn = suffix(column, "_new");
        String oldColumn = suffix(column, "_old");
        String name = "sync_" + identifier(table) + "_" + identifier(column);
        return """
                -- 1. Shadow column
                ALTER TABLE %1$s ADD COLUMN %3$s %5$s;
                -- 2. Keep it in sync with new writes
                CREATE FUNCTION %6$s() RETURNS trigger AS $$
                BEGIN
                  NEW.%3$s := NEW.%2$s::%5$s;
                  RETURN NEW;
                END $$ LANGUAGE plpgsql;
                CREATE TRIGGER %6$s BEFORE INSERT OR UPDATE ON %1$s
                  FOR EACH ROW EXECUTE FUNCTION %6$s();
                -- 3. Backfill: repeat until 0 rows are updated (assumes an id column)
                UPDATE %1$s SET %3$s = %2$s::%5$s
                 WHERE id IN (SELECT id FROM %1$s WHERE %3$s IS NULL AND %2$s IS NOT NULL LIMIT 5000);
                -- 4. Recreate indexes, constraints, defaults and foreign keys on %3$s
                -- 5. Swap names in one short transaction
                BEGIN;
                SET LOCAL lock_timeout = '2s';
                DROP TRIGGER %6$s ON %1$s;
                DROP FUNCTION %6$s();
                ALTER TABLE %1$s RENAME COLUMN %2$s TO %4$s;
                ALTER TABLE %1$s RENAME COLUMN %3$s TO %2$s;
                COMMIT;""".formatted(table, column, newColumn, oldColumn, type, name);
    }

    private static String suffix(String name, String suffix) {
        return name.endsWith("\"")
                ? name.substring(0, name.length() - 1) + suffix + "\""
                : name + suffix;
    }

    private static String identifier(String name) {
        return name.replace("\"", "").replaceAll("\\W", "_");
    }
}