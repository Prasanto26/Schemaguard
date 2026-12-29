package com.schemaguard.controller;

import com.schemaguard.dto.AuditRequest;
import com.schemaguard.dto.AuditResponse;
import com.schemaguard.service.AuditService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/migrations")
public class MigrationAuditController {

    private final AuditService service;

    public MigrationAuditController(AuditService service) {
        this.service = service;
    }

    @PostMapping("/audit")
    public AuditResponse audit(@Valid @RequestBody AuditRequest request) {
        return service.audit(request);
    }

    @GetMapping("/history")
    public List<AuditResponse> history() {
        return service.history();
    }
}