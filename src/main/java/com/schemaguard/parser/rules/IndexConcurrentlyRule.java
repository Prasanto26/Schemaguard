package com.schemaguard.parser.rules;

import com.schemaguard.dto.AstViolation;
import com.schemaguard.parser.MigrationRule;
import com.schemaguard.parser.SafeSqlRewriter;
import com.schemaguard.parser.SqlStatement;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the SQL text because JSqlParser 4.9 cannot parse CONCURRENTLY. */
@Component
public class IndexConcurrentlyRule implements MigrationRule {

    private static final Pattern CREATE_INDEX = Pattern.compile(
            "(?i)^CREATE\\s+(?:UNIQUE\\s+)?INDEX\\b(\\s+CONCURRENTLY\\b)?");

    private final SafeSqlRewriter rewriter;

    public IndexConcurrentlyRule(SafeSqlRewriter rewriter) {
        this.rewriter = rewriter;
    }

    @Override
    public List<AstViolation> check(SqlStatement statement) {
        Matcher matcher = CREATE_INDEX.matcher(statement.sql());
        if (!matcher.find() || matcher.group(1) != null) return List.of();
        return List.of(new AstViolation(
                "RULE_01_INDEX",
                AstViolation.Severity.HIGH,
                statement.sql(),
                "CREATE INDEX takes a SHARE lock, blocking INSERT, UPDATE and DELETE until it finishes. "
                        + "CONCURRENTLY avoids this but cannot run inside a transaction.",
                rewriter.concurrentIndex(statement.sql())));
    }
}