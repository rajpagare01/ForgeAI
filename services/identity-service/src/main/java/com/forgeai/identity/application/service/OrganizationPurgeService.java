package com.forgeai.identity.application.service;

import com.forgeai.identity.application.port.out.*;
import com.forgeai.identity.domain.event.OrganizationPurgedEvent;
import com.forgeai.identity.domain.exception.AccessDeniedException;
import com.forgeai.identity.domain.exception.InvalidCredentialsException;
import com.forgeai.identity.domain.exception.ResourceNotFoundException;
import com.forgeai.identity.domain.model.*;
import com.forgeai.identity.domain.valueobject.OrganizationSlug;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.ApiKeyRepository;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.InvitationRepository;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.OrgPlanQuotaRepository;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.OrgSsoProviderRepository;
import com.forgeai.identity.infrastructure.outbox.OutboxService;
import com.forgeai.identity.notification.persistence.SpringDataNotificationRepository;
import com.forgeai.identity.notification.persistence.SpringDataOutboundWebhookRepository;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class OrganizationPurgeService {

    private final OrganizationRepository organizationRepository;
    private final OrganizationMembershipRepository membershipRepository;
    private final RoleRepository roleRepository;
    private final TeamRepository teamRepository;
    private final TeamMembershipRepository teamMembershipRepository;
    private final InvitationRepository invitationRepository;
    private final WorkspaceRepository workspaceRepository;
    private final ApiKeyRepository apiKeyRepository;
    private final OrgSsoProviderRepository ssoProviderRepository;
    private final OrgPlanQuotaRepository quotaRepository;
    private final SpringDataNotificationRepository notificationRepository;
    private final SpringDataOutboundWebhookRepository webhookRepository;
    private final MfaService mfaService;
    private final AuditService auditService;
    private final SecurityEventService securityEventService;
    private final OutboxService outboxService;
    private final StringRedisTemplate redisTemplate;

    @Autowired
    public OrganizationPurgeService(
            OrganizationRepository organizationRepository,
            OrganizationMembershipRepository membershipRepository,
            RoleRepository roleRepository,
            TeamRepository teamRepository,
            TeamMembershipRepository teamMembershipRepository,
            InvitationRepository invitationRepository,
            WorkspaceRepository workspaceRepository,
            ApiKeyRepository apiKeyRepository,
            OrgSsoProviderRepository ssoProviderRepository,
            OrgPlanQuotaRepository quotaRepository,
            SpringDataNotificationRepository notificationRepository,
            SpringDataOutboundWebhookRepository webhookRepository,
            MfaService mfaService,
            AuditService auditService,
            SecurityEventService securityEventService,
            OutboxService outboxService,
            @Autowired(required = false) StringRedisTemplate redisTemplate) {
        this.organizationRepository = organizationRepository;
        this.membershipRepository = membershipRepository;
        this.roleRepository = roleRepository;
        this.teamRepository = teamRepository;
        this.teamMembershipRepository = teamMembershipRepository;
        this.invitationRepository = invitationRepository;
        this.workspaceRepository = workspaceRepository;
        this.apiKeyRepository = apiKeyRepository;
        this.ssoProviderRepository = ssoProviderRepository;
        this.quotaRepository = quotaRepository;
        this.notificationRepository = notificationRepository;
        this.webhookRepository = webhookRepository;
        this.mfaService = mfaService;
        this.auditService = auditService;
        this.securityEventService = securityEventService;
        this.outboxService = outboxService;
        this.redisTemplate = redisTemplate;
    }

    public record OrgPurgeResult(
            UUID organizationId,
            String status,
            Instant purgedAt,
            boolean outboxEventEmitted
    ) {}

    @Transactional
    public OrgPurgeResult purgeOrganization(
            UUID organizationId,
            UUID actorUserId,
            String confirmationPhrase,
            String mfaCode) {
        Organization org = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        if (org.getStatus() != OrganizationStatus.ACTIVE) {
            throw new ResourceNotFoundException("Organization is already inactive or purged");
        }

        OrganizationMembership membership = membershipRepository.findByUserIdAndOrganizationId(actorUserId, organizationId)
                .filter(m -> m.getStatus() == MembershipStatus.ACTIVE)
                .orElseThrow(() -> new AccessDeniedException("Only an active organization OWNER may purge an organization"));

        Role role = roleRepository.findById(membership.getRoleId())
                .orElseThrow(() -> new AccessDeniedException("Role not found"));
        if (!"OWNER".equalsIgnoreCase(role.getName())) {
            throw new AccessDeniedException("Only an organization OWNER can initiate GDPR purge");
        }

        String originalSlug = org.getSlug() != null ? org.getSlug().value() : organizationId.toString();
        String trimmedConfirm = confirmationPhrase != null ? confirmationPhrase.trim() : "";
        boolean validConfirm = trimmedConfirm.equals(originalSlug)
                || trimmedConfirm.equals("PURGE " + originalSlug)
                || trimmedConfirm.equals("DELETE " + originalSlug);
        if (!validConfirm) {
            throw new IllegalArgumentException("Confirmation phrase must match '" + originalSlug + "' or 'PURGE " + originalSlug + "'");
        }

        if (mfaService != null && mfaService.isMfaEnabled(actorUserId)) {
            if (mfaCode == null || mfaCode.isBlank() || !mfaService.verifyUserMfaCode(actorUserId, mfaCode)) {
                throw new InvalidCredentialsException("Valid MFA code is required to purge organization");
            }
        }

        UUID orgWorkspaceId = workspaceRepository.findByTypeAndOrganizationId(WorkspaceType.ORGANIZATION, organizationId)
                .map(Workspace::getId)
                .orElse(organizationId);

        Instant now = Instant.now();

        // Record immutable audit event before deleting tenant operational data
        if (auditService != null) {
            auditService.recordEvent(
                    organizationId,
                    orgWorkspaceId,
                    actorUserId.toString(),
                    "ORGANIZATION_PURGED",
                    "ORGANIZATION",
                    organizationId.toString(),
                    "PURGE",
                    "SUCCESS",
                    Map.of("slug", originalSlug));
        }
        securityEventService.recordEvent(actorUserId, organizationId, "ORGANIZATION_PURGED", null, null, "{}");

        // Emit cross-service saga event atomically via outbox
        outboxService.publish(OrganizationPurgedEvent.builder()
                .organizationId(organizationId)
                .workspaceId(orgWorkspaceId)
                .slug(originalSlug)
                .actorUserId(actorUserId)
                .timestamp(now)
                .build(), MDC.get("traceId"));

        // Delete org-scoped IAM & notification entities
        apiKeyRepository.deleteByOrganizationId(organizationId);
        ssoProviderRepository.deleteByOrganizationId(organizationId);
        quotaRepository.deleteByOrganizationId(organizationId);
        notificationRepository.deleteByOrganizationId(organizationId);
        webhookRepository.deleteByOrganizationId(organizationId);

        invitationRepository.findByOrganizationId(organizationId).forEach(invitationRepository::delete);

        List<Team> teams = teamRepository.findByOrganizationId(organizationId);
        for (Team team : teams) {
            teamMembershipRepository.findByTeamId(team.getId()).forEach(tm -> teamMembershipRepository.deleteById(tm.getId()));
            teamRepository.deleteById(team.getId());
        }

        List<OrganizationMembership> orgMembers = membershipRepository.findByOrganizationId(organizationId);
        for (OrganizationMembership m : orgMembers) {
            evictRedisKey("user:role:" + m.getUserId() + ":" + organizationId);
            membershipRepository.deleteById(m.getId());
        }

        roleRepository.findByOrganizationId(organizationId).forEach(r -> roleRepository.deleteById(r.getId()));
        workspaceRepository.findByTypeAndOrganizationId(WorkspaceType.ORGANIZATION, organizationId)
                .ifPresent(ws -> workspaceRepository.deleteById(ws.getId()));

        // Scrub org metadata & mark INACTIVE while preserving row integrity for immutable audit refs
        org.setName("[PURGED]");
        org.setDescription(null);
        org.setSlug(new OrganizationSlug("purged-" + organizationId.toString().substring(0, 12)));
        org.setStatus(OrganizationStatus.INACTIVE);
        org.setUpdatedAt(now);
        organizationRepository.save(org);

        evictRedisKey("ai:org:quota:" + organizationId);
        log.info("GDPR purge completed in identity-service for org={} by owner={}", organizationId, actorUserId);

        return new OrgPurgeResult(organizationId, "PURGED", now, true);
    }

    private void evictRedisKey(String key) {
        if (redisTemplate == null) return;
        try {
            redisTemplate.delete(key);
        } catch (Exception e) {
            log.debug("Failed to evict Redis key {}: {}", key, e.getMessage());
        }
    }
}
