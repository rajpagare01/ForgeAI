package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.infrastructure.persistence.entity.TaskWatcherId;
import com.forgeai.project.infrastructure.persistence.entity.TaskWatcherJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SpringDataTaskWatcherRepository extends JpaRepository<TaskWatcherJpaEntity, TaskWatcherId> {
    List<TaskWatcherJpaEntity> findAllByTaskIdOrderByCreatedAtAsc(UUID taskId);
    boolean existsByTaskIdAndUserId(UUID taskId, UUID userId);
    void deleteByTaskIdAndUserId(UUID taskId, UUID userId);
}
