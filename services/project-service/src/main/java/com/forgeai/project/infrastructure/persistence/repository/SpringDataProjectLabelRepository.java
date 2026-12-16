package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.infrastructure.persistence.entity.ProjectLabelJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataProjectLabelRepository extends JpaRepository<ProjectLabelJpaEntity, UUID> {
    Optional<ProjectLabelJpaEntity> findByProjectIdAndNameIgnoreCase(UUID projectId, String name);
    List<ProjectLabelJpaEntity> findAllByProjectIdOrderByNameAsc(UUID projectId);
    List<ProjectLabelJpaEntity> findAllByProjectIdAndIdIn(UUID projectId, Collection<UUID> ids);
}
