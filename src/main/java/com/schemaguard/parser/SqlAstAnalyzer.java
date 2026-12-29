package com.schemaguard.parser;

import com.schemaguard.dto.AstViolation;
import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.UnsupportedStatement;
import net.sf.jsqlparser.statement.alter.Alter;
import net.sf.jsqlparser.statement.alter.AlterOperation;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class SqlAstAnalyzer {

    private final List<MigrationRule> rules;

    public SqlAstAnalyzer(List<MigrationRule> rules) {
        this.rules = rules;
    }

    public List<AstViolation> analyze(String migrationSql) {
        List<AstViolation> violations = new ArrayList<>();
        for (String sql : StatementSplitter.split(migrationSql)) {
            SqlStatement statement = new SqlStatement(sql, parse(sql));
            List<AstViolation> found = rules.stream()
                    .flatMap(rule -> rule.check(statement).stream())
                    .toList();
            violations.addAll(found);
            // Never let SQL we could not read pass as safe
            if (found.isEmpty() && !isUnderstood(statement)) {
                violations.add(new AstViolation(
                        "RULE_00_UNPARSED",
                        AstViolation.Severity.MEDIUM,
                        sql,
                        "This statement could not be parsed, so it was not checked. Review it by hand.",
                        null));
            }
        }
        return violations;
    }

    private static Statement parse(String sql) {
        // Valid PostgreSQL that JSqlParser 4.9 rejects
        String parsable = sql
                .replaceAll("(?i)\\bSET\\s+DATA\\s+TYPE\\b", "TYPE")
                .replaceAll("(?i)\\s+NOT\\s+VALID\\s*$", "");
        try {
            return CCJSqlParserUtil.parse(parsable);
        } catch (JSQLParserException e) {
            return null;
        }
    }

    /** JSqlParser accepts some SQL it does not understand, so a tree alone is not enough. */
    private static boolean isUnderstood(SqlStatement statement) {
        // CREATE INDEX is judged from its text by IndexConcurrentlyRule
        if (statement.sql().matches("(?is)^CREATE\\s+(UNIQUE\\s+)?INDEX\\b.*")) return true;
        if (statement.ast() == null || statement.ast() instanceof UnsupportedStatement) return false;
        if (statement.ast() instanceof Alter alter) {
            return alter.getAlterExpressions().stream().allMatch(expression ->
                    expression.getOperation() != AlterOperation.UNSPECIFIC
                            || expression.toString().toUpperCase(Locale.ROOT).startsWith("VALIDATE CONSTRAINT"));
        }
        return true;
    }
}