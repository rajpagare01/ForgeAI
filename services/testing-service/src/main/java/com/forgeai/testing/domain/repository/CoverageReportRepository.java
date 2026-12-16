package com.forgeai.testing.domain.repository;

import com.forgeai.testing.domain.model.CoverageReport;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CoverageReportRepository {
    CoverageReport save(CoverageReport report);
    Optional<CoverageReport> findLatestByWorkspaceIdAndTestRunId(UUID workspaceId, UUID testRunId);
    List<CoverageReport> findAllByWorkspaceIdAndTestRunId(UUID workspaceId, UUID testRunId);
    List<CoverageReport> findAllByWorkspaceIdAndRepositoryIdOrderByCreatedAtDesc(UUID workspaceId, UUID repositoryId);
    List<CoverageReport> findAllByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);
}
