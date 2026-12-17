package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.infrastructure.persistence.entity.IncidentJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface SpringDataIncidentRepository extends JpaRepository<IncidentJpaEntity, UUID> {
    List<IncidentJpaEntity> findByProjectIdOrderByDetectedAtDesc(UUID projectId);
    List<IncidentJpaEntity> findByProjectIdAndDetectedAtGreaterThanEqualOrderByDetectedAtAsc(UUID projectId, Instant since);
    List<IncidentJpaEntity> findByDeploymentId(UUID deploymentId);
    void deleteByOrganizationId(UUID organizationId);
}
