package com.forgeai.identity.api.controller;

import com.forgeai.identity.application.service.ApiKeyService;
import com.forgeai.identity.infrastructure.security.AuthPrincipalResolver;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/api-keys")
@RequiredArgsConstructor
public class ApiKeyController {

    private final ApiKeyService apiKeyService;

    public record CreateApiKeyRequest(
            @NotBlank String name,
            UUID workspaceId,
            UUID organizationId,
            List<String> scopes,
            Integer expiresInDays
    ) {}

    @PostMapping
    public ResponseEntity<ApiKeyService.CreatedApiKeyView> create(
            Authentication authentication,
            @RequestHeader(value = "X-Workspace-Id", required = false) UUID headerWorkspaceId,
            @RequestHeader(value = "X-Org-Id", required = false) UUID headerOrgId,
            @Valid @RequestBody CreateApiKeyRequest request) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        UUID effectiveWorkspaceId = request.workspaceId() != null ? request.workspaceId() : headerWorkspaceId;
        UUID effectiveOrgId = request.organizationId() != null ? request.organizationId() : headerOrgId;
        ApiKeyService.CreatedApiKeyView created = apiKeyService.createApiKey(
                userId,
                request.name(),
                effectiveWorkspaceId,
                effectiveOrgId,
                request.scopes(),
                request.expiresInDays());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    public ResponseEntity<List<ApiKeyService.ApiKeySummaryView>> list(
            Authentication authentication,
            @RequestParam(required = false) UUID workspaceId,
            @RequestParam(required = false) UUID organizationId,
            @RequestHeader(value = "X-Workspace-Id", required = false) UUID headerWorkspaceId,
            @RequestHeader(value = "X-Org-Id", required = false) UUID headerOrgId) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        UUID effectiveWorkspaceId = workspaceId != null ? workspaceId : headerWorkspaceId;
        UUID effectiveOrgId = organizationId != null ? organizationId : headerOrgId;
        return ResponseEntity.ok(apiKeyService.listApiKeys(userId, effectiveWorkspaceId, effectiveOrgId));
    }

    @DeleteMapping("/{keyId}")
    public ResponseEntity<Void> revoke(
            Authentication authentication,
            @PathVariable UUID keyId) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        apiKeyService.revokeApiKey(userId, keyId);
        return ResponseEntity.noContent().build();
    }
}
