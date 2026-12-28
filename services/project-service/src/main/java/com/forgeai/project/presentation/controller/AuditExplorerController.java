package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.service.AuditExplorerService;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import com.forgeai.project.infrastructure.security.TenantContext;
import com.forgeai.project.infrastructure.security.TenantContextFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/operations")
@RequiredArgsConstructor
public class AuditExplorerController {

    private final AuditExplorerService auditExplorerService;
    private final SpringDataWorkspaceRepository workspaceRepository;

    @Value("${forgeai.security.enforce-internal-marker:true}")
    private boolean enforceInternalMarker;

    @Value("${forgeai.security.internal-secret:}")
    private String internalSecret = "";

    @GetMapping("/audit-explorer")
    public ResponseEntity<?> exploreAuditEvents(
            @RequestHeader(value = "X-ForgeAI-Internal", required = false) String internalHeader,
            @RequestHeader(value = "X-User-Roles", required = false) String rolesHeader,
            @RequestHeader(value = "X-Permissions", required = false) String permissionsHeader,
            @RequestParam(required = false) String service,
            @RequestParam(required = false) String actorId,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(defaultValue = "json") String format) {
        if (enforceInternalMarker && !TenantContextFilter.isValidInternalSecret(internalSecret, internalHeader)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        UUID orgId = TenantContext.getOrganizationId();
        UUID workspaceId = TenantContext.getWorkspaceId();
        UUID userId = TenantContext.getUserId();

        if (orgId == null && workspaceId == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        if (!isAuthorized(orgId, workspaceId, userId, rolesHeader, permissionsHeader)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        boolean csv = "csv".equalsIgnoreCase(format);
        AuditExplorerService.AuditExplorerPage result = auditExplorerService.queryAuditTrail(
                orgId, workspaceId, userId,
                rolesHeader, permissionsHeader,
                service, actorId, eventType, from, to, q,
                page, size, csv
        );

        if (csv) {
            String csvBody = auditExplorerService.toCsv(result.items());
            HttpHeaders headers = new HttpHeaders();
            headers.setContentDisposition(
                    ContentDisposition.attachment().filename("forgeai-audit-explorer.csv", StandardCharsets.UTF_8).build());
            return ResponseEntity.ok()
                    .headers(headers)
                    .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                    .body(csvBody.getBytes(StandardCharsets.UTF_8));
        }

        if (!"json".equalsIgnoreCase(format)) {
            throw new IllegalArgumentException("Unsupported format '" + format + "'. Supported formats: json, csv");
        }
        return ResponseEntity.ok(result);
    }

    private boolean isAuthorized(UUID orgId, UUID workspaceId, UUID userId, String rolesHeader, String permissionsHeader) {
        String effectivePerms = permissionsHeader != null && !permissionsHeader.isBlank()
                ? permissionsHeader
                : String.join(",", TenantContext.getPermissions());

        boolean hasPrivilegeHeaders = (rolesHeader != null && !rolesHeader.isBlank()) || !effectivePerms.isBlank();
        if (hasPrivilegeHeaders) {
            boolean privileged = false;
            if (rolesHeader != null && !rolesHeader.isBlank()) {
                privileged = Arrays.stream(rolesHeader.split(","))
                        .map(s -> s.trim().toUpperCase())
                        .anyMatch(r -> r.equals("OWNER") || r.equals("ADMIN") || r.equals("OPERATOR")
                                || r.equals("ROLE_ADMIN") || r.equals("ROLE_OPERATOR"));
            }
            if (!privileged && !effectivePerms.isBlank()) {
                privileged = Arrays.stream(effectivePerms.split(","))
                        .map(s -> s.trim().toUpperCase())
                        .anyMatch(p -> p.equals("ORGANIZATION_UPDATE") || p.equals("ORGANIZATION_ADMIN")
                                || p.equals("ROLE_ADMINISTER") || p.equals("AUDIT_READ")
                                || p.equals("OPERATIONS_READ") || p.equals("OPERATIONS_WRITE")
                                || p.equals("ORG:ADMIN") || p.equals("ORG:OWNER")
                                || p.equals("ADMIN") || p.equals("*"));
            }
            if (privileged) {
                return true;
            }
            // In personal workspace, owner can view their own workspace audit explorer
            if (orgId == null && workspaceId != null && userId != null) {
                return workspaceRepository.findById(workspaceId)
                        .map(ws -> "PERSONAL".equalsIgnoreCase(ws.getType()) && userId.equals(ws.getOwnerUserId()))
                        .orElse(false);
            }
            return false;
        }
        if (orgId == null && workspaceId != null && userId != null) {
            return workspaceRepository.findById(workspaceId)
                    .map(ws -> "PERSONAL".equalsIgnoreCase(ws.getType()) && userId.equals(ws.getOwnerUserId()))
                    .orElse(false);
        }
        return false;
    }
}
