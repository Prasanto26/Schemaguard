package com.schemaguard.repository;

import com.schemaguard.entity.AuditRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AuditRecordRepository extends JpaRepository<AuditRecord, UUID> {

    List<AuditRecord> findAllByOrderByCreatedAtDesc();
}