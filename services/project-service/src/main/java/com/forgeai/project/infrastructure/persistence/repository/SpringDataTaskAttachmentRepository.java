package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.infrastructure.persistence.entity.TaskAttachmentJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SpringDataTaskAttachmentRepository extends JpaRepository<TaskAttachmentJpaEntity, UUID> {
    List<TaskAttachmentJpaEntity> findAllByTaskIdOrderByCreatedAtDesc(UUID taskId);
}
