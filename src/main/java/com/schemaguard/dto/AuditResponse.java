package com.schemaguard.dto;

import java.util.List;
import java.util.UUID;

public record AuditResponse(
        UUID auditId,
        Verdict verdict,
        int riskScore,
        List<AstViolation> staticViolations,
        SimulationMetrics simulationMetrics) {

    public enum Verdict { APPROVED, WARN, BLOCKED }
}