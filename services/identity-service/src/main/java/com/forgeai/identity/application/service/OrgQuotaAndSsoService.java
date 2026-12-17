package com.forgeai.identity.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.identity.domain.exception.AccessDeniedException;
import com.forgeai.identity.domain.exception.ResourceNotFoundException;
import com.forgeai.identity.domain.model.User;
import com.forgeai.identity.domain.model.UserStatus;
import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.OrgPlanQuotaJpaEntity;
import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.OrgSsoProviderJpaEntity;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.OrgPlanQuotaRepository;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.OrgSsoProviderRepository;
import com.forgeai.identity.application.port.out.OrganizationRepository;
import com.forgeai.identity.domain.model.Organization;
import com.forgeai.identity.domain.model.OrganizationStatus;
import com.forgeai.identity.domain.model.PermissionCode;
import com.forgeai.identity.infrastructure.security.TokenEncryptor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
public class OrgQuotaAndSsoService {

    public static final String DEFAULT_PLAN_TIER = "FREE";
    public static final int DEFAULT_AI_RPM = 60;
    public static final long DEFAULT_AI_DAILY_TOKENS = 100_000L;
    public static final int DEFAULT_GATEWAY_RPM = 300;
    private static final Set<String> VALID_PLAN_TIERS = Set.of("FREE", "PRO", "ENTERPRISE");
    private static final Set<String> VALID_SSO_TYPES = Set.of("OIDC", "SAML");

    private final OrgPlanQuotaRepository quotaRepository;
    private final OrgSsoProviderRepository ssoProviderRepository;
    private final OrganizationRepository organizationRepository;
    private final AuthorizationService authorizationService;
    private final TokenEncryptor tokenEncryptor;
    private final SecurityEventService securityEventService;
    private final StringRedisTemplate redisTemplate;

    @Autowired
    public OrgQuotaAndSsoService(
            OrgPlanQuotaRepository quotaRepository,
            OrgSsoProviderRepository ssoProviderRepository,
            OrganizationRepository organizationRepository,
            AuthorizationService authorizationService,
            TokenEncryptor tokenEncryptor,
            SecurityEventService securityEventService,
            @Autowired(required = false) StringRedisTemplate redisTemplate) {
        this.quotaRepository = quotaRepository;
        this.ssoProviderRepository = ssoProviderRepository;
        this.organizationRepository = organizationRepository;
        this.authorizationService = authorizationService;
        this.tokenEncryptor = tokenEncryptor;
        this.securityEventService = securityEventService;
        this.redisTemplate = redisTemplate;
    }

    public record OrgQuotaView(
            UUID organizationId,
            String planTier,
            int aiRpmLimit,
            long aiDailyTokenLimit,
            int gatewayRpmLimit,
            Instant updatedAt
    ) {}

    public record SsoProviderView(
            UUID id,
            UUID organizationId,
            String providerType,
            String issuerUrl,
            String clientId,
            boolean clientSecretConfigured,
            boolean hasMetadataXml,
            String domainHint,
            boolean enabled,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record SsoDiscoveryView(
            boolean enabled,
            UUID organizationId,
            String providerType,
            String issuerUrl,
            String domainHint
    ) {}

    @Transactional(readOnly = true)
    public OrgQuotaView getQuotas(UUID organizationId) {
        return quotaRepository.findById(organizationId)
                .map(this::toQuotaView)
                .orElseGet(() -> new OrgQuotaView(
                        organizationId,
                        DEFAULT_PLAN_TIER,
                        DEFAULT_AI_RPM,
                        DEFAULT_AI_DAILY_TOKENS,
                        DEFAULT_GATEWAY_RPM,
                        Instant.now()));
    }

    @Transactional(readOnly = true)
    public OrgQuotaView getQuotasForMember(UUID organizationId, UUID actorUserId) {
        requireActiveOrganization(organizationId);
        if (authorizationService.getEffectiveOrganizationPermissions(actorUserId, organizationId).isEmpty()) {
            throw new AccessDeniedException("Organization membership required");
        }
        return getQuotas(organizationId);
    }

    @Transactional
    public OrgQuotaView updateQuotas(
            UUID organizationId,
            UUID actorUserId,
            String planTier,
            Integer aiRpmLimit,
            Long aiDailyTokenLimit,
            Integer gatewayRpmLimit) {
        requireActiveOrganization(organizationId);
        requireOrgAdminPermission(organizationId, actorUserId);

        String normalizedTier = planTier != null ? planTier.trim().toUpperCase(Locale.ROOT) : DEFAULT_PLAN_TIER;
        if (!VALID_PLAN_TIERS.contains(normalizedTier)) {
            throw new IllegalArgumentException("Invalid planTier. Must be FREE, PRO, or ENTERPRISE.");
        }
        int rpm = aiRpmLimit != null ? aiRpmLimit : DEFAULT_AI_RPM;
        long dailyTokens = aiDailyTokenLimit != null ? aiDailyTokenLimit : DEFAULT_AI_DAILY_TOKENS;
        int gwRpm = gatewayRpmLimit != null ? gatewayRpmLimit : DEFAULT_GATEWAY_RPM;

        if (rpm < 1 || rpm > 50_000) {
            throw new IllegalArgumentException("aiRpmLimit must be between 1 and 50000");
        }
        if (dailyTokens < 1_000L || dailyTokens > 1_000_000_000L) {
            throw new IllegalArgumentException("aiDailyTokenLimit must be between 1000 and 1000000000");
        }
        if (gwRpm < 10 || gwRpm > 100_000) {
            throw new IllegalArgumentException("gatewayRpmLimit must be between 10 and 100000");
        }

        OrgPlanQuotaJpaEntity entity = quotaRepository.findById(organizationId)
                .orElseGet(OrgPlanQuotaJpaEntity::new);
        entity.setOrganizationId(organizationId);
        entity.setPlanTier(normalizedTier);
        entity.setAiRpmLimit(rpm);
        entity.setAiDailyTokenLimit(dailyTokens);
        entity.setGatewayRpmLimit(gwRpm);
        entity.setUpdatedAt(Instant.now());

        OrgPlanQuotaJpaEntity saved = quotaRepository.save(entity);
        evictQuotaCache(organizationId);
        securityEventService.recordEvent(
                actorUserId, organizationId, "ORG_QUOTAS_UPDATED", null, null,
                "{\"planTier\":\"" + normalizedTier + "\"}");
        return toQuotaView(saved);
    }

    @Transactional(readOnly = true)
    public List<SsoProviderView> listSsoProviders(UUID organizationId, UUID actorUserId) {
        requireActiveOrganization(organizationId);
        if (authorizationService.getEffectiveOrganizationPermissions(actorUserId, organizationId).isEmpty()) {
            throw new AccessDeniedException("Organization membership required");
        }
        return ssoProviderRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId)
                .stream()
                .map(this::toSsoView)
                .toList();
    }

    @Transactional
    public SsoProviderView upsertSsoProvider(
            UUID organizationId,
            UUID actorUserId,
            UUID providerId,
            String providerType,
            String issuerUrl,
            String clientId,
            String clientSecret,
            String metadataXml,
            String domainHint,
            Boolean enabled) {
        requireActiveOrganization(organizationId);
        requireOrgAdminPermission(organizationId, actorUserId);

        String type = providerType != null ? providerType.trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_SSO_TYPES.contains(type)) {
            throw new IllegalArgumentException("providerType must be OIDC or SAML");
        }

        OrgSsoProviderJpaEntity entity;
        if (providerId != null) {
            entity = ssoProviderRepository.findById(providerId)
                    .filter(p -> organizationId.equals(p.getOrganizationId()))
                    .orElseThrow(() -> new ResourceNotFoundException("SSO provider not found"));
        } else {
            entity = new OrgSsoProviderJpaEntity();
            entity.setOrganizationId(organizationId);
        }

        entity.setProviderType(type);
        entity.setIssuerUrl(issuerUrl != null ? issuerUrl.trim() : null);
        entity.setClientId(clientId != null ? clientId.trim() : null);
        if (clientSecret != null && !clientSecret.isBlank()) {
            entity.setClientSecretEncrypted(tokenEncryptor.encrypt(clientSecret.trim()));
        }
        if (metadataXml != null) {
            entity.setMetadataXml(metadataXml);
        }
        entity.setDomainHint(domainHint != null && !domainHint.isBlank()
                ? domainHint.trim().toLowerCase(Locale.ROOT)
                : null);
        entity.setEnabled(Boolean.TRUE.equals(enabled));

        OrgSsoProviderJpaEntity saved = ssoProviderRepository.save(entity);
        securityEventService.recordEvent(
                actorUserId, organizationId, "ORG_SSO_PROVIDER_SAVED", null, null,
                "{\"providerType\":\"" + type + "\",\"enabled\":" + saved.isEnabled() + "}");
        return toSsoView(saved);
    }

    @Transactional
    public void deleteSsoProvider(UUID organizationId, UUID actorUserId, UUID providerId) {
        requireActiveOrganization(organizationId);
        requireOrgAdminPermission(organizationId, actorUserId);
        OrgSsoProviderJpaEntity entity = ssoProviderRepository.findById(providerId)
                .filter(p -> organizationId.equals(p.getOrganizationId()))
                .orElseThrow(() -> new ResourceNotFoundException("SSO provider not found"));
        ssoProviderRepository.delete(entity);
        securityEventService.recordEvent(actorUserId, organizationId, "ORG_SSO_PROVIDER_DELETED", null, null, "{}");
    }

    @Transactional(readOnly = true)
    public SsoDiscoveryView discoverByDomain(String domain) {
        if (domain == null || domain.isBlank()) {
            return new SsoDiscoveryView(false, null, null, null, null);
        }
        String normalized = domain.trim().toLowerCase(Locale.ROOT);
        int atIdx = normalized.indexOf('@');
        final String lookupDomain = (atIdx >= 0 && atIdx < normalized.length() - 1)
                ? normalized.substring(atIdx + 1)
                : normalized;
        return ssoProviderRepository.findFirstByDomainHintIgnoreCaseAndEnabledTrue(lookupDomain)
                .map(p -> new SsoDiscoveryView(true, p.getOrganizationId(), p.getProviderType(), p.getIssuerUrl(), p.getDomainHint()))
                .orElseGet(() -> new SsoDiscoveryView(false, null, null, null, lookupDomain));
    }

    private void requireActiveOrganization(UUID organizationId) {
        Organization org = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        if (org.getStatus() != OrganizationStatus.ACTIVE) {
            throw new ResourceNotFoundException("Organization is not active");
        }
    }

    private void requireOrgAdminPermission(UUID organizationId, UUID actorUserId) {
        if (!authorizationService.hasOrganizationPermission(
                actorUserId, organizationId, PermissionCode.ORGANIZATION_UPDATE.getValue())) {
            throw new AccessDeniedException("Organization administrator privileges required");
        }
    }

    private void evictQuotaCache(UUID organizationId) {
        if (redisTemplate == null || organizationId == null) {
            return;
        }
        try {
            redisTemplate.delete("ai:org:quota:" + organizationId);
        } catch (Exception e) {
            log.warn("Failed to evict AI org quota cache for {}: {}", organizationId, e.getMessage());
        }
    }

    private OrgQuotaView toQuotaView(OrgPlanQuotaJpaEntity entity) {
        return new OrgQuotaView(
                entity.getOrganizationId(),
                entity.getPlanTier(),
                entity.getAiRpmLimit(),
                entity.getAiDailyTokenLimit(),
                entity.getGatewayRpmLimit(),
                entity.getUpdatedAt());
    }

    private SsoProviderView toSsoView(OrgSsoProviderJpaEntity entity) {
        return new SsoProviderView(
                entity.getId(),
                entity.getOrganizationId(),
                entity.getProviderType(),
                entity.getIssuerUrl(),
                entity.getClientId(),
                entity.getClientSecretEncrypted() != null && !entity.getClientSecretEncrypted().isBlank(),
                entity.getMetadataXml() != null && !entity.getMetadataXml().isBlank(),
                entity.getDomainHint(),
                entity.isEnabled(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
