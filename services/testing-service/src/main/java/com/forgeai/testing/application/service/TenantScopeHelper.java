package com.forgeai.testing.application.service;

import com.forgeai.testing.infrastructure.security.TenantContext;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class TenantScopeHelper {

    public record TenantScope(UUID effectiveWorkspaceId, UUID organizationId, String scope, String actorUserId) {
    }

    public TenantScope resolve(UUID workspaceId, UUID organizationId, String scope) {
        return resolve(workspaceId, organizationId, scope, TenantContext.getUserId());
    }

    public TenantScope resolve(UUID workspaceId, UUID organizationId, String scope, UUID userId) {
        UUID effectiveWsId = organizationId != null ? organizationId : workspaceId;
        if (effectiveWsId == null) {
            throw new IllegalArgumentException("Workspace ID or Organization ID must be provided via tenant context");
        }
        String effectiveScope = organizationId != null
                ? "ORGANIZATION"
                : (scope != null && !scope.isBlank() ? scope.trim().toUpperCase() : "PERSONAL");
        String actor = userId != null ? userId.toString() : null;
        return new TenantScope(effectiveWsId, organizationId, effectiveScope, actor);
    }

    public TenantScope currentTenant() {
        return resolve(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                TenantContext.getUserId()
        );
    }
}
