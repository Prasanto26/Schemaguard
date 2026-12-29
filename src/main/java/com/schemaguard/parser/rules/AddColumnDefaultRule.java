package com.schemaguard.parser.rules;

import com.schemaguard.dto.AstViolation;
import com.schemaguard.parser.MigrationRule;
import com.schemaguard.parser.SafeSqlRewriter;
import com.schemaguard.parser.SqlStatement;
import net.sf.jsqlparser.statement.alter.Alter;
import net.sf.jsqlparser.statement.alter.AlterExpression;
import net.sf.jsqlparser.statement.alter.AlterOperation;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class AddColumnDefaultRule implements MigrationRule {

    private static final Set<String> VOLATILE_FUNCTIONS = Set.of(
            "clock_timestamp", "timeofday", "random", "gen_random_uuid", "uuid_generate_v4", "nextval");

    private final SafeSqlRewriter rewriter;

    public AddColumnDefaultRule(SafeSqlRewriter rewriter) {
        this.rewriter = rewriter;
    }

    @Override
    public List<AstViolation> check(SqlStatement statement) {
        if (!(statement.ast() instanceof Alter alter)) return List.of();
        List<AstViolation> violations = new ArrayList<>();
        String table = alter.getTable().getFullyQualifiedName();
        for (AlterExpression expression : alter.getAlterExpressions()) {
            if (expression.getOperation() != AlterOperation.ADD || expression.getColDataTypeList() == null) {
                continue;
            }
            for (AlterExpression.ColumnDataType column : expression.getColDataTypeList()) {
                List<String> specs = column.getColumnSpecs() == null ? List.of() : column.getColumnSpecs();
                boolean notNull = isNotNull(specs);
                String defaultSql = defaultValue(specs);
                boolean isVolatile = defaultSql != null && isVolatile(defaultSql);
                if (!isVolatile && !(notNull && defaultSql == null)) continue;

                String explanation = isVolatile
                        ? "A volatile DEFAULT rewrites the whole table under an ACCESS EXCLUSIVE lock."
                        : "NOT NULL without a DEFAULT fails on a table that has rows, after asking for "
                                + "an ACCESS EXCLUSIVE lock.";
                violations.add(new AstViolation(
                        "RULE_03_ADD_COL",
                        AstViolation.Severity.HIGH,
                        statement.sql(),
                        explanation,
                        rewriter.addColumnInSteps(table, column.getColumnName(),
                                column.getColDataType().toString(), defaultSql, notNull)));
            }
        }
        return violations;
    }

    private static boolean isNotNull(List<String> specs) {
        for (int i = 0; i + 1 < specs.size(); i++) {
            if (specs.get(i).equalsIgnoreCase("NOT") && specs.get(i + 1).equalsIgnoreCase("NULL")) return true;
        }
        return false;
    }

    /** Returns the text after DEFAULT, or null if there is no usable default. */
    private static String defaultValue(List<String> specs) {
        for (int i = 0; i + 1 < specs.size(); i++) {
            if (!specs.get(i).equalsIgnoreCase("DEFAULT")) continue;
            StringBuilder value = new StringBuilder(specs.get(i + 1));
            if (i + 2 < specs.size() && specs.get(i + 2).startsWith("(")) value.append(specs.get(i + 2));
            return value.toString().equalsIgnoreCase("NULL") ? null : value.toString();
        }
        return null;
    }

    private static boolean isVolatile(String defaultSql) {
        String name = defaultSql.toLowerCase(Locale.ROOT).split("\\(", 2)[0].strip();
        return VOLATILE_FUNCTIONS.contains(name.substring(name.lastIndexOf('.') + 1));
    }
}