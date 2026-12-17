package com.forgeai.testing.application.service;

import com.forgeai.testing.infrastructure.persistence.entity.TestResultArtifactJpaEntity;
import com.forgeai.testing.infrastructure.storage.LocalTestArtifactStorageAdapter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TestingTenantPurgeService {

    @PersistenceContext
    private EntityManager entityManager;

    private final LocalTestArtifactStorageAdapter artifactStorageAdapter;

    @Autowired(required = false)
    private AuditService auditService;

    public record PurgeSummary(UUID organizationId, int runsDeleted, int suitesDeleted, int artifactsRemoved) {}

    @Transactional
    public PurgeSummary purgeOrganization(UUID organizationId, UUID actorUserId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("organizationId is required");
        }

        List<TestResultArtifactJpaEntity> artifacts = entityManager.createQuery(
                        "SELECT a FROM TestResultArtifactJpaEntity a WHERE a.organizationId = :orgId",
                        TestResultArtifactJpaEntity.class)
                .setParameter("orgId", organizationId)
                .getResultList();
        int artifactsRemoved = 0;
        for (TestResultArtifactJpaEntity artifact : artifacts) {
            try {
                artifactStorageAdapter.deleteQuietly(artifact.getStorageKey());
                artifactsRemoved++;
            } catch (Exception e) {
                log.warn("[GDPR Purge] Failed to remove test artifact {}: {}", artifact.getStorageKey(), e.getMessage());
            }
        }

        entityManager.createQuery("DELETE FROM TestResultArtifactJpaEntity a WHERE a.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM TestResultJpaEntity r WHERE r.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM CoverageReportJpaEntity c WHERE c.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM QualityGatePolicyJpaEntity q WHERE q.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM TestCaseQuarantineJpaEntity q WHERE q.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM TestRetentionPolicyJpaEntity r WHERE r.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        int runsDeleted = entityManager.createQuery("DELETE FROM TestRunJpaEntity r WHERE r.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createNativeQuery(
                        "DELETE FROM test_plan_suites WHERE test_plan_id IN (SELECT id FROM test_plans WHERE organization_id = :orgId)")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM TestPlanJpaEntity p WHERE p.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM TestCaseJpaEntity c WHERE c.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        int suitesDeleted = entityManager.createQuery("DELETE FROM TestSuiteJpaEntity s WHERE s.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM OutboxEventEntity o WHERE o.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();

        if (auditService != null && (runsDeleted > 0 || suitesDeleted > 0 || artifactsRemoved > 0)) {
            auditService.recordEvent(
                    organizationId,
                    actorUserId != null ? actorUserId.toString() : "gdpr-saga",
                    "ORGANIZATION_PURGED",
                    "ORGANIZATION",
                    organizationId.toString(),
                    "PURGE",
                    "SUCCESS",
                    Map.of("runsDeleted", runsDeleted, "suitesDeleted", suitesDeleted, "artifactsRemoved", artifactsRemoved)
            );
        }

        log.info("[GDPR Purge] Purged testing-service data for organization {}: runs={}, suites={}, artifacts={}",
                organizationId, runsDeleted, suitesDeleted, artifactsRemoved);
        return new PurgeSummary(organizationId, runsDeleted, suitesDeleted, artifactsRemoved);
    }
}
