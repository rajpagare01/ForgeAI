package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.infrastructure.persistence.entity.TaskJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataTaskRepository extends JpaRepository<TaskJpaEntity, UUID>, JpaSpecificationExecutor<TaskJpaEntity> {

    @Query("SELECT DISTINCT t FROM TaskJpaEntity t LEFT JOIN FETCH t.labels WHERE t.id = :id AND t.deletedAt IS NULL")
    Optional<TaskJpaEntity> findActiveByIdWithLabels(@Param("id") UUID id);

    @Query("SELECT DISTINCT t FROM TaskJpaEntity t LEFT JOIN FETCH t.labels WHERE t.id = :id AND t.organizationId = :orgId AND t.deletedAt IS NULL")
    Optional<TaskJpaEntity> findActiveByIdAndOrganizationIdWithLabels(@Param("id") UUID id, @Param("orgId") UUID organizationId);

    Optional<TaskJpaEntity> findByProjectIdAndTaskKeyAndDeletedAtIsNull(UUID projectId, String taskKey);
    Optional<TaskJpaEntity> findByOrganizationIdAndTaskKeyAndDeletedAtIsNull(UUID organizationId, String taskKey);
    Optional<TaskJpaEntity> findByOrganizationIdAndTaskKeyIgnoreCaseAndDeletedAtIsNull(UUID organizationId, String taskKey);
    Optional<TaskJpaEntity> findByWorkspaceIdAndTaskKeyIgnoreCaseAndDeletedAtIsNull(UUID workspaceId, String taskKey);
    List<TaskJpaEntity> findAllByTaskKeyIgnoreCaseAndDeletedAtIsNull(String taskKey);

    @Query("SELECT DISTINCT t FROM TaskJpaEntity t LEFT JOIN FETCH t.labels WHERE t.organizationId = :orgId AND t.projectId = :projectId AND t.deletedAt IS NULL ORDER BY t.boardRank ASC, t.createdAt ASC")
    List<TaskJpaEntity> findActiveByOrganizationIdAndProjectIdWithLabels(@Param("orgId") UUID organizationId, @Param("projectId") UUID projectId);

    List<TaskJpaEntity> findAllByOrganizationIdAndProjectIdInAndDeletedAtIsNull(UUID organizationId, Collection<UUID> projectIds);

    @Query("SELECT DISTINCT t FROM TaskJpaEntity t LEFT JOIN FETCH t.labels WHERE t.organizationId = :orgId AND t.projectId = :projectId AND t.status = :status AND t.deletedAt IS NULL ORDER BY t.boardRank ASC, t.createdAt ASC")
    List<TaskJpaEntity> findActiveByOrganizationIdAndProjectIdAndStatusWithLabels(@Param("orgId") UUID organizationId, @Param("projectId") UUID projectId, @Param("status") TaskStatus status);

    @Query("SELECT DISTINCT t FROM TaskJpaEntity t LEFT JOIN FETCH t.labels WHERE t.projectId = :projectId AND t.deletedAt IS NULL ORDER BY t.boardRank ASC, t.createdAt ASC")
    List<TaskJpaEntity> findActiveByProjectIdWithLabels(@Param("projectId") UUID projectId);

    List<TaskJpaEntity> findAllByProjectIdInAndDeletedAtIsNull(Collection<UUID> projectIds);

    @Query("SELECT DISTINCT t FROM TaskJpaEntity t LEFT JOIN FETCH t.labels WHERE t.projectId = :projectId AND t.status = :status AND t.deletedAt IS NULL ORDER BY t.boardRank ASC, t.createdAt ASC")
    List<TaskJpaEntity> findActiveByProjectIdAndStatusWithLabels(@Param("projectId") UUID projectId, @Param("status") TaskStatus status);

    List<TaskJpaEntity> findAllByOrganizationIdAndAssigneeIdAndDeletedAtIsNull(UUID organizationId, UUID assigneeId);

    @Query("SELECT DISTINCT t FROM TaskJpaEntity t LEFT JOIN FETCH t.labels WHERE t.id IN :ids AND t.deletedAt IS NULL")
    List<TaskJpaEntity> findAllByIdInWithLabels(@Param("ids") Collection<UUID> ids);

    @Query("SELECT DISTINCT t FROM TaskJpaEntity t LEFT JOIN FETCH t.labels WHERE t.id IN :ids AND t.projectId = :projectId AND t.deletedAt IS NULL")
    List<TaskJpaEntity> findAllByIdInAndProjectIdWithLabels(@Param("ids") Collection<UUID> ids, @Param("projectId") UUID projectId);

    long countByProjectIdAndStatusAndDeletedAtIsNull(UUID projectId, TaskStatus status);

    @Query("SELECT DISTINCT t FROM TaskJpaEntity t LEFT JOIN FETCH t.labels WHERE t.projectId = :projectId AND t.sprintId = :sprintId AND t.deletedAt IS NULL ORDER BY t.boardRank ASC, t.createdAt ASC")
    List<TaskJpaEntity> findActiveByProjectIdAndSprintIdWithLabels(@Param("projectId") UUID projectId, @Param("sprintId") UUID sprintId);

    List<TaskJpaEntity> findAllByProjectIdAndSprintIdInAndDeletedAtIsNull(UUID projectId, Collection<UUID> sprintIds);

    @Query("SELECT DISTINCT t FROM TaskJpaEntity t LEFT JOIN FETCH t.labels WHERE t.projectId = :projectId AND t.parentTaskId = :parentTaskId AND t.deletedAt IS NULL ORDER BY t.createdAt ASC")
    List<TaskJpaEntity> findActiveByProjectIdAndParentTaskIdWithLabels(@Param("projectId") UUID projectId, @Param("parentTaskId") UUID parentTaskId);

    @Query("SELECT t.parentTaskId, COUNT(t), SUM(CASE WHEN t.status = com.forgeai.project.domain.model.TaskStatus.DONE THEN 1 ELSE 0 END) "
            + "FROM TaskJpaEntity t WHERE t.projectId = :projectId AND t.parentTaskId IN :parentIds AND t.deletedAt IS NULL GROUP BY t.parentTaskId")
    List<Object[]> countSubtasksByParentIds(@Param("projectId") UUID projectId, @Param("parentIds") Collection<UUID> parentIds);

    boolean existsByProjectIdAndTaskKey(UUID projectId, String taskKey);
}
