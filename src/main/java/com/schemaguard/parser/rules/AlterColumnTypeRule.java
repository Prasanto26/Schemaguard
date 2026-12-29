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
import java.util.regex.Pattern;

@Component
public class AlterColumnTypeRule implements MigrationRule {

    // Separates "ALTER COLUMN x TYPE ..." from SET NOT NULL, SET DEFAULT and so on
    private static final Pattern TYPE_CHANGE = Pattern.compile(
            "(?is)^ALTER\\s+(?:COLUMN\\s+)?(?:\"[^\"]+\"|\\w+)\\s+TYPE\\s.*");

    private final SafeSqlRewriter rewriter;

    public AlterColumnTypeRule(SafeSqlRewriter rewriter) {
        this.rewriter = rewriter;
    }

    @Override
    public List<AstViolation> check(SqlStatement statement) {
        if (!(statement.ast() instanceof Alter alter)) return List.of();
        List<AstViolation> violations = new ArrayList<>();
        String table = alter.getTable().getFullyQualifiedName();
        for (AlterExpression expression : alter.getAlterExpressions()) {
            if (expression.getOperation() != AlterOperation.ALTER
                    || !TYPE_CHANGE.matcher(expression.toString()).matches()) {
                continue;
            }
            for (AlterExpression.ColumnDataType column : expression.getColDataTypeList()) {
                violations.add(new AstViolation(
                        "RULE_04_TYPE_CHG",
                        AstViolation.Severity.HIGH,
                        statement.sql(),
                        "Changing a column type usually rewrites the table under an ACCESS EXCLUSIVE lock.",
                        rewriter.changeType(table, column.getColumnName(),
                                column.getColDataType().toString())));
            }
        }
        return violations;
    }
}