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

@Component
public class DropColumnRule implements MigrationRule {

    private final SafeSqlRewriter rewriter;

    public DropColumnRule(SafeSqlRewriter rewriter) {
        this.rewriter = rewriter;
    }

    @Override
    public List<AstViolation> check(SqlStatement statement) {
        if (!(statement.ast() instanceof Alter alter)) return List.of();
        List<AstViolation> violations = new ArrayList<>();
        String table = alter.getTable().getFullyQualifiedName();
        for (AlterExpression expression : alter.getAlterExpressions()) {
            if (expression.getOperation() == AlterOperation.DROP && expression.getColumnName() != null) {
                violations.add(new AstViolation(
                        "RULE_02_DROP_COL",
                        AstViolation.Severity.HIGH,
                        statement.sql(),
                        "DROP COLUMN takes an ACCESS EXCLUSIVE lock and breaks running code that "
                                + "still uses the column.",
                        rewriter.dropColumn(table, expression.getColumnName())));
            }
        }
        return violations;
    }
}