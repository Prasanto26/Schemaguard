package com.schemaguard.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.schemaguard.dto.AstViolation;
import com.schemaguard.dto.AuditRequest;
import com.schemaguard.dto.AuditResponse;
import com.schemaguard.dto.SimulationMetrics;
import com.schemaguard.entity.AuditRecord;
import com.schemaguard.parser.SqlAstAnalyzer;
import com.schemaguard.repository.AuditRecordRepository;
import com.schemaguard.simulator.SandboxSimulationService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AuditService {

    private final SqlAstAnalyzer analyzer;
    private final SandboxSimulationService sandbox;
    private final AuditRecordRepository repository;
    private final ObjectMapper objectMapper;

    public AuditService(SqlAstAnalyzer analyzer, SandboxSimulationService sandbox,
                        AuditRecordRepository repository, ObjectMapper objectMapper) {
        this.analyzer = analyzer;
        this.sandbox = sandbox;
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public AuditResponse audit(AuditRequest request) {
        List<AstViolation> violations = new ArrayList<>(analyzer.analyze(request.migrationSql()));
        SimulationMetrics metrics = request.runDynamicSimulation() ? simulate(request, violations) : null;

        boolean tooSlow = metrics != null && metrics.maxLockWaitMs() > request.maxAllowedLockMs();
        AuditResponse.Verdict verdict = tooSlow ? AuditResponse.Verdict.BLOCKED : verdict(violations);
        int riskScore = tooSlow ? Math.max(85, riskScore(violations)) : riskScore(violations);
        AuditResponse response = new AuditResponse(UUID.randomUUID(), verdict, riskScore, violations, metrics);

        String suggestedSql = violations.stream()
                .map(AstViolation::suggestedSafeSql)
                .filter(Objects::nonNull)
                .collect(Collectors.joining("\n\n"));

        repository.save(new AuditRecord(
                response.auditId(), request.migrationName(), verdict.name(),
                riskScore, request.migrationSql(), suggestedSql,
                metrics == null ? null : metrics.maxLockWaitMs(),
                metrics == null ? null : metrics.blockedConcurrentQueries(),
                toJson(response), LocalDateTime.now()));
        return response;
    }

    private SimulationMetrics simulate(AuditRequest request, List<AstViolation> violations) {
        if (isBlank(request.baselineSchemaSql()) || isBlank(request.targetTableName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Simulation needs baselineSchemaSql and targetTableName");
        }
        try {
            return sandbox.simulate(request.baselineSchemaSql(), request.targetTableName(),
                    request.seedRowCount(), request.migrationSql());
        } catch (SandboxSimulationService.MigrationFailedException e) {
            violations.add(new AstViolation("SIMULATION_FAILED", AstViolation.Severity.HIGH,
                    request.migrationSql(), "The migration failed in the sandbox: " + e.getMessage(), null));
            return null;
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public List<AuditResponse> history() {
        return repository.findAllByOrderByCreatedAtDesc().stream()
                .map(record -> fromJson(record.getReportJson()))
                .toList();
    }

    private static AuditResponse.Verdict verdict(List<AstViolation> violations) {
        if (violations.isEmpty()) return AuditResponse.Verdict.APPROVED;
        boolean high = violations.stream()
                .anyMatch(v -> v.severity() == AstViolation.Severity.HIGH);
        return high ? AuditResponse.Verdict.BLOCKED : AuditResponse.Verdict.WARN;
    }

    private static int riskScore(List<AstViolation> violations) {
        if (violations.isEmpty()) return 0;
        int worst = violations.stream()
                .mapToInt(v -> switch (v.severity()) {
                    case HIGH -> 85;
                    case MEDIUM -> 40;
                    case LOW -> 15;
                })
                .max()
                .orElse(0);
        return Math.min(100, worst + 5 * (violations.size() - 1));
    }

    private String toJson(AuditResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not save the report", e);
        }
    }

    private AuditResponse fromJson(String json) {
        try {
            return objectMapper.readValue(json, AuditResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not read a saved report", e);
        }
    }
}