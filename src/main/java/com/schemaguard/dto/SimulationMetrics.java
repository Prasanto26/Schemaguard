package com.schemaguard.dto;

public record SimulationMetrics(
        int rowsSeeded,
        long migrationExecutionMs,
        long maxLockWaitMs,
        int blockedConcurrentQueries,
        String lockTypeObserved) {
}