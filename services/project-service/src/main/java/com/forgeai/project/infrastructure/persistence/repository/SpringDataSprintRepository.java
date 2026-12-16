package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.domain.model.SprintStatus;
import com.forgeai.project.infrastructure.persistence.entity.SprintJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataSprintRepository extends JpaRepository<SprintJpaEntity, UUID> {
    Optional<SprintJpaEntity> findByProjectIdAndStatus(UUID projectId, SprintStatus status);
    List<SprintJpaEntity> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);
}
