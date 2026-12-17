package com.forgeai.identity.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.identity.application.port.out.UserRepository;
import com.forgeai.identity.application.port.out.WorkspaceRepository;
import com.forgeai.identity.domain.exception.AccessDeniedException;
import com.forgeai.identity.domain.exception.ResourceNotFoundException;
import com.forgeai.identity.domain.model.User;
import com.forgeai.identity.domain.model.UserStatus;
import com.forgeai.identity.domain.model.Workspace;
import com.forgeai.identity.domain.model.WorkspaceType;
import com.forgeai.identity.domain.model.PermissionCode;
import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.ApiKeyJpaEntity;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.ApiKeyRepository;
import com.forgeai.identity.infrastructure.security.IamCryptoUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
public class ApiKeyService {

    private final ApiKeyRepository apiKeyRepository;
    private final WorkspaceRepository workspaceRepository;
    private final UserRepository userRepository;
    private final AuthorizationService authorizationService;
    private final SecurityEventService securityEventService;
    private final ObjectMapper objectMapper;
    private final StringRedisTemplate redisTemplate;

    @Autowired
    public ApiKeyService(
            ApiKeyRepository apiKeyRepository,
            WorkspaceRepository workspaceRepository,
            UserRepository userRepository,
            AuthorizationService authorizationService,
            SecurityEventService securityEventService,
            ObjectMapper objectMapper,
            @Autowired(required = false) StringRedisTemplate redisTemplate) {
        this.apiKeyRepository = apiKeyRepository;
        this.workspaceRepository = workspaceRepository;
        this.userRepository = userRepository;
        this.authorizationService = authorizationService;
        this.securityEventService = securityEventService;
        this.objectMapper = objectMapper;
        this.redisTemplate = redisTemplate;
    }

    public record CreatedApiKeyView(
            UUID id,
            String name,
            String keyPrefix,
            String apiKey,
            UUID workspaceId,
            UUID organizationId,
            List<String> scopes,
            Instant expiresAt,
            Instant createdAt
    ) {}

    public record ApiKeySummaryView(
            UUID id,
            String name,
            String keyPrefix,
            UUID workspaceId,
            UUID organizationId,
            List<String> scopes,
            Instant lastUsedAt,
            Instant expiresAt,
            Instant createdAt
    ) {}

    public record ApiKeyVerifyView(
            boolean valid,
            UUID keyId,
            UUID userId,
            UUID workspaceId,
            UUID organizationId,
            List<String> scopes
    ) {}

    @Transactional
    public CreatedApiKeyView createApiKey(
            UUID actorUserId,
            String name,
            UUID workspaceId,
            UUID organizationId,
            List<String> requestedScopes,
            Integer expiresInDays) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("API key name is required");
        }
        User user = userRepository.findById(actorUserId)
                .filter(u -> u.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new AccessDeniedException("User account is not active"));

        Workspace targetWorkspace = resolveTargetWorkspace(actorUserId, workspaceId, organizationId);
        UUID resolvedOrgId = targetWorkspace.getType() == WorkspaceType.ORGANIZATION
                ? targetWorkspace.getOrganizationId()
                : null;

        List<String> grantedScopes;
        if (resolvedOrgId != null) {
            Set<String> effectivePerms = authorizationService.getEffectiveOrganizationPermissions(actorUserId, resolvedOrgId);
            if (effectivePerms.isEmpty()) {
                throw new AccessDeniedException("Active organization membership required to issue organization API keys");
            }
            if (requestedScopes == null || requestedScopes.isEmpty()) {
                grantedScopes = List.copyOf(effectivePerms);
            } else {
                for (String scope : requestedScopes) {
                    if (!effectivePerms.contains(scope)) {
                        throw new AccessDeniedException("Requested scope '" + scope + "' exceeds caller permissions");
                    }
                }
                grantedScopes = requestedScopes.stream().distinct().toList();
            }
        } else {
            if (!actorUserId.equals(targetWorkspace.getOwnerUserId())) {
                throw new AccessDeniedException("Personal workspace access denied");
            }
            grantedScopes = (requestedScopes == null || requestedScopes.isEmpty())
                    ? List.of("PROJECT_READ", "PROJECT_CREATE", "PROJECT_UPDATE", "PROJECT_DELETE", "TASK_ASSIGN")
                    : requestedScopes.stream().distinct().toList();
        }

        if (expiresInDays != null && (expiresInDays < 1 || expiresInDays > 3650)) {
            throw new IllegalArgumentException("expiresInDays must be between 1 and 3650");
        }

        String[] generated = IamCryptoUtil.generateApiKey();
        String prefix = generated[0];
        String rawKey = generated[1];
        String keyHash = generated[2];

        Instant now = Instant.now();
        Instant expiresAt = expiresInDays != null ? now.plus(expiresInDays, ChronoUnit.DAYS) : null;

        ApiKeyJpaEntity entity = new ApiKeyJpaEntity();
        entity.setUserId(user.getId());
        entity.setWorkspaceId(targetWorkspace.getId());
        entity.setOrganizationId(resolvedOrgId);
        entity.setName(name.trim());
        entity.setKeyPrefix(prefix);
        entity.setKeyHash(keyHash);
        entity.setScopesJson(writeScopes(grantedScopes));
        entity.setExpiresAt(expiresAt);
        entity.setCreatedAt(now);

        ApiKeyJpaEntity saved = apiKeyRepository.save(entity);
        securityEventService.recordEvent(
                actorUserId, resolvedOrgId, "API_KEY_CREATED", null, null,
                "{\"keyId\":\"" + saved.getId() + "\",\"prefix\":\"" + prefix + "\"}");

        return new CreatedApiKeyView(
                saved.getId(),
                saved.getName(),
                saved.getKeyPrefix(),
                rawKey,
                saved.getWorkspaceId(),
                saved.getOrganizationId(),
                grantedScopes,
                saved.getExpiresAt(),
                saved.getCreatedAt()
        );
    }

    @Transactional(readOnly = true)
    public List<ApiKeySummaryView> listApiKeys(UUID actorUserId, UUID workspaceId, UUID organizationId) {
        if (organizationId != null) {
            boolean isAdmin = authorizationService.hasOrganizationPermission(
                    actorUserId, organizationId, PermissionCode.ORGANIZATION_UPDATE.getValue());
            List<ApiKeyJpaEntity> keys = apiKeyRepository.findByOrganizationIdAndRevokedAtIsNullOrderByCreatedAtDesc(organizationId);
            return keys.stream()
                    .filter(k -> isAdmin || actorUserId.equals(k.getUserId()))
                    .map(this::toSummary)
                    .toList();
        }
        if (workspaceId != null) {
            Workspace ws = workspaceRepository.findById(workspaceId)
                    .orElseThrow(() -> new ResourceNotFoundException("Workspace not found"));
            if (ws.getType() == WorkspaceType.PERSONAL && !actorUserId.equals(ws.getOwnerUserId())) {
                throw new AccessDeniedException("Workspace access denied");
            }
            if (ws.getType() == WorkspaceType.ORGANIZATION
                    && authorizationService.getEffectiveOrganizationPermissions(actorUserId, ws.getOrganizationId()).isEmpty()) {
                throw new AccessDeniedException("Organization membership required");
            }
            return apiKeyRepository.findByWorkspaceIdAndRevokedAtIsNullOrderByCreatedAtDesc(workspaceId).stream()
                    .filter(k -> actorUserId.equals(k.getUserId()))
                    .map(this::toSummary)
                    .toList();
        }
        return apiKeyRepository.findByUserIdAndRevokedAtIsNullOrderByCreatedAtDesc(actorUserId).stream()
                .map(this::toSummary)
                .toList();
    }

    @Transactional
    public void revokeApiKey(UUID actorUserId, UUID apiKeyId) {
        ApiKeyJpaEntity entity = apiKeyRepository.findById(apiKeyId)
                .orElseThrow(() -> new ResourceNotFoundException("API key not found"));

        boolean owner = actorUserId.equals(entity.getUserId());
        boolean orgAdmin = entity.getOrganizationId() != null && authorizationService.hasOrganizationPermission(
                actorUserId, entity.getOrganizationId(), PermissionCode.ORGANIZATION_UPDATE.getValue());
        if (!owner && !orgAdmin) {
            throw new AccessDeniedException("You do not have permission to revoke this API key");
        }

        if (entity.getRevokedAt() == null) {
            entity.setRevokedAt(Instant.now());
            apiKeyRepository.save(entity);
            evictCache(entity.getKeyHash());
            securityEventService.recordEvent(
                    actorUserId, entity.getOrganizationId(), "API_KEY_REVOKED", null, null,
                    "{\"keyId\":\"" + entity.getId() + "\"}");
        }
    }

    @Transactional
    public ApiKeyVerifyView verifyRawKey(String rawKey) {
        if (rawKey == null || !rawKey.startsWith("fai_") || rawKey.length() < 16) {
            return new ApiKeyVerifyView(false, null, null, null, null, List.of());
        }
        String keyHash = IamCryptoUtil.sha256Hex(rawKey.trim());
        var entityOpt = apiKeyRepository.findByKeyHash(keyHash);
        if (entityOpt.isEmpty()) {
            return new ApiKeyVerifyView(false, null, null, null, null, List.of());
        }
        ApiKeyJpaEntity entity = entityOpt.get();
        Instant now = Instant.now();
        if (entity.getRevokedAt() != null || (entity.getExpiresAt() != null && !entity.getExpiresAt().isAfter(now))) {
            return new ApiKeyVerifyView(false, null, null, null, null, List.of());
        }
        var userOpt = userRepository.findById(entity.getUserId());
        if (userOpt.isEmpty() || userOpt.get().getStatus() != UserStatus.ACTIVE) {
            return new ApiKeyVerifyView(false, null, null, null, null, List.of());
        }
        if (entity.getOrganizationId() != null
                && authorizationService.getEffectiveOrganizationPermissions(entity.getUserId(), entity.getOrganizationId()).isEmpty()) {
            return new ApiKeyVerifyView(false, null, null, null, null, List.of());
        }

        entity.setLastUsedAt(now);
        apiKeyRepository.save(entity);
        return new ApiKeyVerifyView(
                true,
                entity.getId(),
                entity.getUserId(),
                entity.getWorkspaceId(),
                entity.getOrganizationId(),
                readScopes(entity.getScopesJson())
        );
    }

    private Workspace resolveTargetWorkspace(UUID actorUserId, UUID workspaceId, UUID organizationId) {
        if (workspaceId != null) {
            Workspace ws = workspaceRepository.findById(workspaceId)
                    .orElseThrow(() -> new ResourceNotFoundException("Workspace not found"));
            if (organizationId != null && !organizationId.equals(ws.getOrganizationId())) {
                throw new AccessDeniedException("Workspace does not belong to specified organization");
            }
            return ws;
        }
        if (organizationId != null) {
            return workspaceRepository.findByTypeAndOrganizationId(WorkspaceType.ORGANIZATION, organizationId)
                    .orElseThrow(() -> new ResourceNotFoundException("Organization workspace not found"));
        }
        return workspaceRepository.findByTypeAndOwnerUserId(WorkspaceType.PERSONAL, actorUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Personal workspace not found"));
    }

    private void evictCache(String keyHash) {
        if (redisTemplate == null || keyHash == null) {
            return;
        }
        try {
            redisTemplate.delete("gateway:apikey:" + keyHash);
        } catch (Exception e) {
            log.warn("Failed to evict gateway API key cache: {}", e.getMessage());
        }
    }

    private ApiKeySummaryView toSummary(ApiKeyJpaEntity entity) {
        return new ApiKeySummaryView(
                entity.getId(),
                entity.getName(),
                entity.getKeyPrefix(),
                entity.getWorkspaceId(),
                entity.getOrganizationId(),
                readScopes(entity.getScopesJson()),
                entity.getLastUsedAt(),
                entity.getExpiresAt(),
                entity.getCreatedAt()
        );
    }

    private String writeScopes(List<String> scopes) {
        try {
            return objectMapper.writeValueAsString(scopes);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize API key scopes", e);
        }
    }

    private List<String> readScopes(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }
}
