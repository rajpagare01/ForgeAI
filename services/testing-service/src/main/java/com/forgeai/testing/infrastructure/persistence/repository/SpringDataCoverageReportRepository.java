package com.forgeai.testing.infrastructure.persistence.repository;

import com.forgeai.testing.infrastructure.persistence.entity.CoverageReportJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataCoverageReportRepository extends JpaRepository<CoverageReportJpaEntity, UUID> {
    Optional<CoverageReportJpaEntity> findFirstByWorkspaceIdAndTestRunIdOrderByCreatedAtDesc(UUID workspaceId, UUID testRunId);
    List<CoverageReportJpaEntity> findAllByWorkspaceIdAndTestRunIdOrderByCreatedAtDesc(UUID workspaceId, UUID testRunId);
    List<CoverageReportJpaEntity> findAllByWorkspaceIdAndRepositoryIdOrderByCreatedAtDesc(UUID workspaceId, UUID repositoryId);
    List<CoverageReportJpaEntity> findAllByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);
}
