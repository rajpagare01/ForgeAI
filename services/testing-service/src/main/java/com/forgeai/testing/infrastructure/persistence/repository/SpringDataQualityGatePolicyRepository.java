package com.forgeai.testing.infrastructure.persistence.repository;

import com.forgeai.testing.infrastructure.persistence.entity.QualityGatePolicyJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataQualityGatePolicyRepository extends JpaRepository<QualityGatePolicyJpaEntity, UUID> {
    Optional<QualityGatePolicyJpaEntity> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<QualityGatePolicyJpaEntity> findAllByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);
    List<QualityGatePolicyJpaEntity> findAllByWorkspaceIdAndActiveTrueOrderByCreatedAtDesc(UUID workspaceId);
}
