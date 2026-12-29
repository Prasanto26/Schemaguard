package com.schemaguard.dto;

public record AstViolation(
        String ruleId,
        Severity severity,
        String statement,
        String explanation,
        String suggestedSafeSql) {

    public enum Severity { LOW, MEDIUM, HIGH }
}