package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.infrastructure.persistence.entity.ProjectWorkflowColumnJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataProjectWorkflowColumnRepository extends JpaRepository<ProjectWorkflowColumnJpaEntity, UUID> {
    List<ProjectWorkflowColumnJpaEntity> findAllByProjectIdOrderByPositionAsc(UUID projectId);
    Optional<ProjectWorkflowColumnJpaEntity> findByProjectIdAndStatusKey(UUID projectId, TaskStatus statusKey);
}
