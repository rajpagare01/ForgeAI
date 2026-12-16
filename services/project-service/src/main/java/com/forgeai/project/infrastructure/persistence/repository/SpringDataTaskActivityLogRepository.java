package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.infrastructure.persistence.entity.TaskActivityLogJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SpringDataTaskActivityLogRepository extends JpaRepository<TaskActivityLogJpaEntity, UUID> {
    List<TaskActivityLogJpaEntity> findAllByTaskIdOrderByCreatedAtDesc(UUID taskId);
    List<TaskActivityLogJpaEntity> findAllByProjectIdOrderByCreatedAtAsc(UUID projectId);
}
