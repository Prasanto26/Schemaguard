package com.schemaguard.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "audit_records")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class AuditRecord {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String migrationName;

    @Column(nullable = false, length = 20)
    private String verdict;

    @Column(nullable = false)
    private int riskScore;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String migrationSql;

    @Column(columnDefinition = "TEXT")
    private String suggestedSql;

    private Long maxLockWaitMs;

    private Integer blockedQueriesCount;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reportJson;

    private LocalDateTime createdAt;
}