package com.forgeai.testing.infrastructure.persistence.repository;

import com.forgeai.testing.infrastructure.persistence.entity.TestPlanJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataTestPlanRepository extends JpaRepository<TestPlanJpaEntity, UUID> {
    Optional<TestPlanJpaEntity> findByIdAndWorkspaceIdAndDeletedAtIsNull(UUID id, UUID workspaceId);
    List<TestPlanJpaEntity> findAllByWorkspaceIdAndDeletedAtIsNullOrderByCreatedAtDesc(UUID workspaceId);
    List<TestPlanJpaEntity> findAllByWorkspaceIdAndProjectIdAndDeletedAtIsNullOrderByCreatedAtDesc(UUID workspaceId, UUID projectId);
}
