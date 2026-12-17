package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.infrastructure.persistence.entity.DeploymentJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface SpringDataDeploymentRepository extends JpaRepository<DeploymentJpaEntity, UUID> {
    List<DeploymentJpaEntity> findByProjectIdOrderByStartedAtDesc(UUID projectId);
    List<DeploymentJpaEntity> findByProjectIdAndStartedAtGreaterThanEqualOrderByStartedAtAsc(UUID projectId, Instant since);
    void deleteByOrganizationId(UUID organizationId);
}
