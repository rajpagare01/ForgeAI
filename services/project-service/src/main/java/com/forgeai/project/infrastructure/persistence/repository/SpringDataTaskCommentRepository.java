package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.infrastructure.persistence.entity.TaskCommentJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataTaskCommentRepository extends JpaRepository<TaskCommentJpaEntity, UUID> {
    Optional<TaskCommentJpaEntity> findByIdAndDeletedAtIsNull(UUID id);
    List<TaskCommentJpaEntity> findAllByTaskIdAndDeletedAtIsNullOrderByCreatedAtAsc(UUID taskId);
}
