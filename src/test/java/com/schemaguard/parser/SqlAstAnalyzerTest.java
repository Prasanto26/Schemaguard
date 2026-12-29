package com.schemaguard.parser;

import com.schemaguard.dto.AstViolation;
import com.schemaguard.parser.rules.AddColumnDefaultRule;
import com.schemaguard.parser.rules.AlterColumnTypeRule;
import com.schemaguard.parser.rules.DropColumnRule;
import com.schemaguard.parser.rules.IndexConcurrentlyRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlAstAnalyzerTest {

    private final SafeSqlRewriter rewriter = new SafeSqlRewriter();
    private final SqlAstAnalyzer analyzer = new SqlAstAnalyzer(List.of(
            new IndexConcurrentlyRule(rewriter),
            new DropColumnRule(rewriter),
            new AddColumnDefaultRule(rewriter),
            new AlterColumnTypeRule(rewriter)));

    private List<String> ruleIds(String sql) {
        return analyzer.analyze(sql).stream().map(AstViolation::ruleId).toList();
    }

    @Test
    void flagsBlockingIndexAndSuggestsConcurrently() {
        List<AstViolation> result = analyzer.analyze("CREATE INDEX idx_orders_user_id ON orders(user_id);");

        assertEquals(1, result.size());
        assertEquals("RULE_01_INDEX", result.get(0).ruleId());
        assertEquals("CREATE INDEX CONCURRENTLY idx_orders_user_id ON orders(user_id);",
                result.get(0).suggestedSafeSql());
    }

    @Test
    void flagsDropColumn() {
        assertEquals(List.of("RULE_02_DROP_COL"), ruleIds("ALTER TABLE orders DROP COLUMN status;"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ALTER TABLE orders ADD COLUMN region VARCHAR(10) NOT NULL",
            "ALTER TABLE orders ADD COLUMN token uuid DEFAULT gen_random_uuid()",
            "ALTER TABLE orders ADD COLUMN seen timestamptz NOT NULL DEFAULT clock_timestamp()"})
    void flagsRiskyAddColumn(String sql) {
        assertEquals(List.of("RULE_03_ADD_COL"), ruleIds(sql));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ALTER TABLE orders ALTER COLUMN user_id TYPE BIGINT",
            "ALTER TABLE orders ALTER COLUMN user_id SET DATA TYPE BIGINT",
            "ALTER TABLE orders ALTER total TYPE numeric(12,2) USING total::numeric(12,2)"})
    void flagsTypeChange(String sql) {
        assertEquals(List.of("RULE_04_TYPE_CHG"), ruleIds(sql));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CREATE INDEX CONCURRENTLY idx ON orders(user_id)",
            "create unique index concurrently if not exists idx on orders (user_id)",
            "ALTER TABLE orders ADD COLUMN note TEXT",
            "ALTER TABLE orders ADD COLUMN region VARCHAR(10) NOT NULL DEFAULT 'in'",
            "ALTER TABLE orders ALTER COLUMN user_id SET NOT NULL",
            "ALTER TABLE orders ALTER COLUMN user_id SET DEFAULT 5",
            "ALTER TABLE orders ALTER COLUMN user_id DROP NOT NULL",
            "ALTER TABLE orders ALTER COLUMN user_id DROP DEFAULT",
            "ALTER TABLE orders DROP CONSTRAINT orders_total_check",
            "ALTER TABLE orders VALIDATE CONSTRAINT orders_total_check",
            "ALTER TABLE orders ADD CONSTRAINT c CHECK (total > 0) NOT VALID"})
    void allowsSafeStatements(String sql) {
        assertEquals(List.of(), ruleIds(sql));
    }

    @Test
    void checksEveryStatementAndIgnoresComments() {
        String script = """
                -- add index; then clean up
                CREATE INDEX a ON orders(user_id);
                /* ALTER TABLE orders DROP COLUMN ignored; */
                ALTER TABLE orders DROP COLUMN status, DROP COLUMN total;
                """;

        assertEquals(List.of("RULE_01_INDEX", "RULE_02_DROP_COL", "RULE_02_DROP_COL"), ruleIds(script));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ALTER TABLE orders FROBNICATE everything",
            "ALTER TABEL orders DROP status"})
    void warnsAboutSqlItDoesNotUnderstand(String sql) {
        assertEquals(List.of("RULE_00_UNPARSED"), ruleIds(sql));
    }

    @Test
    void typeChangeRewriteKeepsQuotedNamesValid() {
        String safeSql = analyzer.analyze("ALTER TABLE orders ALTER COLUMN \"userId\" TYPE BIGINT")
                .get(0).suggestedSafeSql();

        assertTrue(safeSql.contains("ADD COLUMN \"userId_new\" BIGINT"));
    }
}