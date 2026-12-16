package com.forgeai.testing.infrastructure.persistence.repository;

import com.forgeai.testing.infrastructure.persistence.entity.TestResultArtifactJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataTestResultArtifactRepository extends JpaRepository<TestResultArtifactJpaEntity, UUID> {
    Optional<TestResultArtifactJpaEntity> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<TestResultArtifactJpaEntity> findAllByWorkspaceIdAndTestRunIdAndTestResultIdOrderByCreatedAtAsc(
            UUID workspaceId, UUID testRunId, UUID testResultId);
    List<TestResultArtifactJpaEntity> findAllByWorkspaceIdAndCreatedAtBefore(UUID workspaceId, Instant cutoff);
}
