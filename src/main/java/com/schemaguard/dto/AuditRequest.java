package com.schemaguard.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record AuditRequest(
        @NotBlank String migrationName,
        String baselineSchemaSql,
        @NotBlank String migrationSql,
        String targetTableName,
        @Min(0) @Max(1_000_000) Integer seedRowCount,
        Boolean runDynamicSimulation,
        @Min(1) Integer maxAllowedLockMs) {

    public AuditRequest {
        if (seedRowCount == null) seedRowCount = 50_000;
        if (runDynamicSimulation == null) runDynamicSimulation = false;
        if (maxAllowedLockMs == null) maxAllowedLockMs = 200;
    }
}