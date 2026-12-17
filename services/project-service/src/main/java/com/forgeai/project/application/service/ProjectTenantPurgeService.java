package com.forgeai.project.application.service;

import com.forgeai.project.infrastructure.persistence.entity.IdempotencyRecordJpaEntity;
import com.forgeai.project.infrastructure.persistence.entity.TaskAttachmentJpaEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataIdempotencyRecordRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectTenantPurgeService {

    private static final String OPERATION = "GDPR_ORG_PURGE";

    @PersistenceContext
    private EntityManager entityManager;

    private final SpringDataIdempotencyRecordRepository idempotencyRepository;
    private final AttachmentStoragePort attachmentStoragePort;

    @Autowired(required = false)
    private AuditService auditService;

    public record PurgeSummary(UUID organizationId, boolean alreadyPurged, int projectsDeleted, int attachmentsRemoved) {}

    @Transactional
    public PurgeSummary purgeOrganization(UUID organizationId, UUID actorUserId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("organizationId is required");
        }
        String scopeKey = organizationId.toString();
        String idemKey = "org-purge:" + organizationId;

        if (idempotencyRepository.findByScopeKeyAndOperationAndIdempotencyKey(scopeKey, OPERATION, idemKey).isPresent()) {
            log.info("[GDPR Purge] Organization {} already purged in project-service (idempotent skip)", organizationId);
            return new PurgeSummary(organizationId, true, 0, 0);
        }

        List<UUID> projectIds = entityManager.createQuery(
                        "SELECT p.id FROM ProjectJpaEntity p WHERE p.organizationId = :orgId", UUID.class)
                .setParameter("orgId", organizationId)
                .getResultList();

        int attachmentsRemoved = 0;
        if (!projectIds.isEmpty()) {
            List<TaskAttachmentJpaEntity> attachments = entityManager.createQuery(
                            "SELECT a FROM TaskAttachmentJpaEntity a WHERE a.projectId IN :projectIds",
                            TaskAttachmentJpaEntity.class)
                    .setParameter("projectIds", projectIds)
                    .getResultList();
            for (TaskAttachmentJpaEntity att : attachments) {
                try {
                    attachmentStoragePort.delete(att.getStorageKey());
                    attachmentsRemoved++;
                } catch (Exception e) {
                    log.warn("[GDPR Purge] Failed to delete physical attachment key {}: {}", att.getStorageKey(), e.getMessage());
                }
            }
        }

        // Delete organization-scoped records in FK-safe order; keep immutable audit_events
        entityManager.createQuery("DELETE FROM IncidentJpaEntity i WHERE i.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM DeploymentJpaEntity d WHERE d.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();

        if (!projectIds.isEmpty()) {
            entityManager.createQuery("DELETE FROM TaskAttachmentJpaEntity a WHERE a.projectId IN :pids")
                    .setParameter("pids", projectIds).executeUpdate();
            entityManager.createQuery("DELETE FROM TaskCommentJpaEntity c WHERE c.projectId IN :pids")
                    .setParameter("pids", projectIds).executeUpdate();
            entityManager.createQuery("DELETE FROM TaskActivityLogJpaEntity l WHERE l.projectId IN :pids")
                    .setParameter("pids", projectIds).executeUpdate();
            entityManager.createQuery("DELETE FROM TaskDependencyJpaEntity d WHERE d.projectId IN :pids")
                    .setParameter("pids", projectIds).executeUpdate();
            entityManager.createQuery(
                            "DELETE FROM TaskWatcherJpaEntity w WHERE w.taskId IN (SELECT t.id FROM TaskJpaEntity t WHERE t.organizationId = :orgId)")
                    .setParameter("orgId", organizationId).executeUpdate();
            entityManager.createNativeQuery(
                            "DELETE FROM task_labels WHERE task_id IN (SELECT id FROM tasks WHERE organization_id = :orgId)")
                    .setParameter("orgId", organizationId).executeUpdate();
            entityManager.createQuery("DELETE FROM ProjectWorkflowColumnJpaEntity c WHERE c.projectId IN :pids")
                    .setParameter("pids", projectIds).executeUpdate();
            entityManager.createQuery("DELETE FROM ProjectRepositoryLinkJpaEntity l WHERE l.projectId IN :pids")
                    .setParameter("pids", projectIds).executeUpdate();
            entityManager.createQuery("DELETE FROM SprintJpaEntity s WHERE s.projectId IN :pids")
                    .setParameter("pids", projectIds).executeUpdate();
            entityManager.createQuery("DELETE FROM MilestoneJpaEntity m WHERE m.projectId IN :pids")
                    .setParameter("pids", projectIds).executeUpdate();
        }

        entityManager.createQuery("DELETE FROM CodeLinkJpaEntity c WHERE c.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM TraceabilityLinkJpaEntity t WHERE t.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM TraceabilitySnapshotJpaEntity s WHERE s.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM TaskJpaEntity t WHERE t.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM ProjectLabelJpaEntity l WHERE l.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM RequirementJpaEntity r WHERE r.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        entityManager.createQuery("DELETE FROM ProjectJpaEntity p WHERE p.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();
        if (!projectIds.isEmpty()) {
            List<String> projectIdStrings = projectIds.stream().map(UUID::toString).toList();
            entityManager.createQuery("DELETE FROM OutboxEventEntity o WHERE o.aggregateId IN :aggIds")
                    .setParameter("aggIds", projectIdStrings).executeUpdate();
        }
        entityManager.createQuery("DELETE FROM WorkspaceJpaEntity w WHERE w.organizationId = :orgId")
                .setParameter("orgId", organizationId).executeUpdate();

        idempotencyRepository.save(IdempotencyRecordJpaEntity.builder()
                .id(UUID.randomUUID())
                .scopeKey(scopeKey)
                .operation(OPERATION)
                .idempotencyKey(idemKey)
                .requestHash(scopeKey)
                .httpStatus(200)
                .responseJson("{\"purged\":true}")
                .createdAt(Instant.now())
                .build());

        if (auditService != null) {
            auditService.recordEvent(
                    organizationId,
                    organizationId,
                    actorUserId != null ? actorUserId.toString() : "gdpr-saga",
                    "ORGANIZATION_PURGED",
                    "ORGANIZATION",
                    organizationId.toString(),
                    "PURGE",
                    "SUCCESS",
                    Map.of("projectsDeleted", projectIds.size(), "attachmentsRemoved", attachmentsRemoved)
            );
        }

        log.info("[GDPR Purge] Purged project-service data for organization {}: {} projects, {} attachment files",
                organizationId, projectIds.size(), attachmentsRemoved);
        return new PurgeSummary(organizationId, false, projectIds.size(), attachmentsRemoved);
    }
}
