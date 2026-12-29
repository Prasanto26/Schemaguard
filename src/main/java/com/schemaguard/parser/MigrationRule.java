package com.schemaguard.parser;

import com.schemaguard.dto.AstViolation;

import java.util.List;

public interface MigrationRule {

    List<AstViolation> check(SqlStatement statement);
}