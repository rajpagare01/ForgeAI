package com.forgeai.testing.domain.repository;

import com.forgeai.testing.domain.model.TestResultArtifact;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TestResultArtifactRepository {
    TestResultArtifact save(TestResultArtifact artifact);
    Optional<TestResultArtifact> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<TestResultArtifact> findAllByWorkspaceIdAndTestRunIdAndTestResultId(UUID workspaceId, UUID testRunId, UUID testResultId);
    List<TestResultArtifact> findAllByWorkspaceIdAndCreatedAtBefore(UUID workspaceId, Instant cutoff);
    void deleteById(UUID id);
}
