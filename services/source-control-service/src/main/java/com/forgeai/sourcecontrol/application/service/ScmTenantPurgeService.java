package com.forgeai.sourcecontrol.application.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScmTenantPurgeService {

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired(required = false)
    private AuditService auditService;

    public record PurgeSummary(UUID organizationId, int repositoriesDeleted, int checkRunsDeleted, int installationsDeleted) {}

    @Transactional
    public PurgeSummary purgeOrganization(UUID organizationId, UUID actorUserId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("organizationId is required");
        }
        int checkRuns = entityManager.createQuery("DELETE FROM PrCheckRunJpaEntity c WHERE c.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM PullRequestJpaEntity p WHERE p.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM CommitJpaEntity c WHERE c.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM RepositoryGovernanceRuleJpaEntity g WHERE g.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        int repos = entityManager.createQuery("DELETE FROM RepositoryJpaEntity r WHERE r.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        int installations = entityManager.createQuery("DELETE FROM GitHubInstallationJpaEntity i WHERE i.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM GitHubInstallationStateJpaEntity s WHERE s.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM OutboxEventEntity o WHERE o.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM WorkspaceJpaEntity w WHERE w.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();

        if (auditService != null && (repos > 0 || checkRuns > 0 || installations > 0)) {
            auditService.recordEvent(
                    organizationId,
                    organizationId,
                    actorUserId != null ? actorUserId.toString() : "gdpr-saga",
                    "ORGANIZATION_PURGED",
                    "ORGANIZATION",
                    organizationId.toString(),
                    "PURGE",
                    "SUCCESS",
                    Map.of("repositoriesDeleted", repos, "checkRunsDeleted", checkRuns, "installationsDeleted", installations)
            );
        }

        log.info("[GDPR Purge] Purged source-control-service data for organization {}: repos={}, checks={}, installations={}",
                organizationId, repos, checkRuns, installations);
        return new PurgeSummary(organizationId, repos, checkRuns, installations);
    }
}
