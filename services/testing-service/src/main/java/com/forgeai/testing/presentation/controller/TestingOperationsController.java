package com.forgeai.testing.presentation.controller;

import com.forgeai.testing.application.service.AuditService;
import com.forgeai.testing.infrastructure.persistence.entity.AuditEventEntity;
import com.forgeai.testing.infrastructure.security.TenantContextFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class TestingOperationsController {

    private final AuditService auditService;

    @Value("${forgeai.security.internal-secret:}")
    private String internalSecret = "";

    @GetMapping({"/api/v1/operations/audit-events", "/internal/operations/audit-events"})
    public ResponseEntity<List<AuditEventEntity>> getRecentAuditEvents(
            @RequestHeader(value = "X-Organization-Id", required = false) String orgHeader,
            @RequestHeader(value = "X-Org-Id", required = false) String altOrgHeader,
            @RequestHeader(value = "X-Workspace-Id", required = false) String wsHeader,
            @RequestHeader(value = "X-ForgeAI-Internal", required = false) String internalHeader,
            @RequestParam(defaultValue = "50") int limit) {
        if (!TenantContextFilter.isValidInternalSecret(internalSecret, internalHeader)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        String rawOrg = (orgHeader != null && !orgHeader.isBlank()) ? orgHeader : altOrgHeader;
        int capped = Math.max(1, Math.min(limit, 200));
        try {
            if (rawOrg != null && !rawOrg.isBlank()) {
                return ResponseEntity.ok(auditService.getRecentEventsForTenant(UUID.fromString(rawOrg.trim()), capped));
            }
            if (wsHeader != null && !wsHeader.isBlank()) {
                return ResponseEntity.ok(auditService.getRecentEventsForWorkspace(UUID.fromString(wsHeader.trim()), capped));
            }
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }
}
