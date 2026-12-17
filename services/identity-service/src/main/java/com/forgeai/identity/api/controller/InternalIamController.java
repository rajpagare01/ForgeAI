package com.forgeai.identity.api.controller;

import com.forgeai.identity.application.service.ApiKeyService;
import com.forgeai.identity.application.service.OrgQuotaAndSsoService;
import com.forgeai.identity.domain.exception.OrganizationAccessDeniedException;
import com.forgeai.identity.infrastructure.security.SecurityConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping({"/internal", "/internal/v1", "/api/v1/internal"})
@RequiredArgsConstructor
public class InternalIamController {

    private final ApiKeyService apiKeyService;
    private final OrgQuotaAndSsoService orgQuotaAndSsoService;
    private final com.forgeai.identity.application.service.AuditService auditService;

    @Value("${forgeai.security.internal-secret:}")
    private String internalSecret = "";

    public record VerifyApiKeyRequest(String apiKey) {}

    @PostMapping("/api-keys/verify")
    public ResponseEntity<ApiKeyService.ApiKeyVerifyView> verifyApiKey(
            @RequestHeader(value = "X-ForgeAI-Internal", required = false) String internalMarker,
            @RequestBody VerifyApiKeyRequest request) {
        requireInternalMarker(internalMarker);
        String key = request != null ? request.apiKey() : null;
        return ResponseEntity.ok(apiKeyService.verifyRawKey(key));
    }

    @GetMapping("/organizations/{orgId}/quotas")
    public ResponseEntity<OrgQuotaAndSsoService.OrgQuotaView> getOrgQuotas(
            @RequestHeader(value = "X-ForgeAI-Internal", required = false) String internalMarker,
            @PathVariable UUID orgId) {
        requireInternalMarker(internalMarker);
        return ResponseEntity.ok(orgQuotaAndSsoService.getQuotas(orgId));
    }

    @GetMapping("/operations/audit-events")
    public ResponseEntity<java.util.List<com.forgeai.identity.infrastructure.adapter.out.persistence.entity.AuditEventEntity>> getAuditEvents(
            @RequestHeader(value = "X-ForgeAI-Internal", required = false) String internalMarker,
            @RequestHeader(value = "X-Org-Id", required = false) UUID orgId,
            @RequestHeader(value = "X-Organization-Id", required = false) UUID altOrgId,
            @RequestHeader(value = "X-Workspace-Id", required = false) UUID workspaceId,
            @RequestParam(defaultValue = "100") int limit) {
        requireInternalMarker(internalMarker);
        UUID effectiveOrg = orgId != null ? orgId : altOrgId;
        if (effectiveOrg != null) {
            return ResponseEntity.ok(auditService.getRecentEventsForOrg(effectiveOrg, limit));
        }
        if (workspaceId != null) {
            return ResponseEntity.ok(auditService.getRecentEventsForWorkspace(workspaceId, limit));
        }
        throw new OrganizationAccessDeniedException("Tenant context required");
    }

    private void requireInternalMarker(String internalMarker) {
        if (!SecurityConfig.isValidInternalSecret(internalSecret, internalMarker)) {
            throw new OrganizationAccessDeniedException("Internal service attestation header is required");
        }
    }
}
