package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.domain.model.DependencyType;
import com.forgeai.project.infrastructure.persistence.entity.TaskDependencyJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface SpringDataTaskDependencyRepository extends JpaRepository<TaskDependencyJpaEntity, UUID> {

    @Query("SELECT d FROM TaskDependencyJpaEntity d WHERE d.sourceTaskId = :taskId OR d.targetTaskId = :taskId ORDER BY d.createdAt ASC")
    List<TaskDependencyJpaEntity> findAllInvolvingTask(@Param("taskId") UUID taskId);

    List<TaskDependencyJpaEntity> findAllByProjectIdOrderByCreatedAtAsc(UUID projectId);

    boolean existsBySourceTaskIdAndTargetTaskIdAndDependencyType(
            UUID sourceTaskId, UUID targetTaskId, DependencyType dependencyType);
}
