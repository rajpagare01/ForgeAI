package com.forgeai.testing.infrastructure.persistence.adapter;

import com.forgeai.testing.domain.model.ArtifactType;
import com.forgeai.testing.domain.model.TestResultArtifact;
import com.forgeai.testing.domain.repository.TestResultArtifactRepository;
import com.forgeai.testing.infrastructure.persistence.entity.TestResultArtifactJpaEntity;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataTestResultArtifactRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TestResultArtifactRepositoryAdapter implements TestResultArtifactRepository {

    private final SpringDataTestResultArtifactRepository jpaRepository;

    @Override
    public TestResultArtifact save(TestResultArtifact artifact) {
        TestResultArtifactJpaEntity e = TestResultArtifactJpaEntity.builder()
                .id(artifact.getId())
                .workspaceId(artifact.getWorkspaceId())
                .organizationId(artifact.getOrganizationId())
                .scope(artifact.getScope() != null ? artifact.getScope()
                        : (artifact.getOrganizationId() != null ? "ORGANIZATION" : "PERSONAL"))
                .testRunId(artifact.getTestRunId())
                .testResultId(artifact.getTestResultId())
                .artifactType(artifact.getArtifactType().name())
                .fileName(artifact.getFileName())
                .contentType(artifact.getContentType())
                .sizeBytes(artifact.getSizeBytes())
                .storageKey(artifact.getStorageKey())
                .createdAt(artifact.getCreatedAt())
                .build();
        return toDomain(jpaRepository.saveAndFlush(e));
    }

    @Override
    public Optional<TestResultArtifact> findByIdAndWorkspaceId(UUID id, UUID workspaceId) {
        return jpaRepository.findByIdAndWorkspaceId(id, workspaceId).map(this::toDomain);
    }

    @Override
    public List<TestResultArtifact> findAllByWorkspaceIdAndTestRunIdAndTestResultId(
            UUID workspaceId, UUID testRunId, UUID testResultId) {
        return jpaRepository.findAllByWorkspaceIdAndTestRunIdAndTestResultIdOrderByCreatedAtAsc(
                workspaceId, testRunId, testResultId).stream().map(this::toDomain).toList();
    }

    @Override
    public List<TestResultArtifact> findAllByWorkspaceIdAndCreatedAtBefore(UUID workspaceId, Instant cutoff) {
        return jpaRepository.findAllByWorkspaceIdAndCreatedAtBefore(workspaceId, cutoff).stream()
                .map(this::toDomain).toList();
    }

    @Override
    public void deleteById(UUID id) {
        jpaRepository.deleteById(id);
    }

    private TestResultArtifact toDomain(TestResultArtifactJpaEntity e) {
        return TestResultArtifact.builder()
                .id(e.getId())
                .workspaceId(e.getWorkspaceId())
                .organizationId(e.getOrganizationId())
                .scope(e.getScope())
                .testRunId(e.getTestRunId())
                .testResultId(e.getTestResultId())
                .artifactType(ArtifactType.valueOf(e.getArtifactType()))
                .fileName(e.getFileName())
                .contentType(e.getContentType())
                .sizeBytes(e.getSizeBytes())
                .storageKey(e.getStorageKey())
                .createdAt(e.getCreatedAt())
                .build();
    }
}
