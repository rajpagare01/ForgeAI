package com.forgeai.testing.infrastructure.persistence.repository;

import com.forgeai.testing.infrastructure.persistence.entity.TestRunJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataTestRunRepository extends JpaRepository<TestRunJpaEntity, UUID> {
    Optional<TestRunJpaEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);
    Optional<TestRunJpaEntity> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    Optional<TestRunJpaEntity> findByRepositoryIdAndWorkflowRunId(UUID repositoryId, Long workflowRunId);
    List<TestRunJpaEntity> findAllByOrganizationId(UUID organizationId);
    List<TestRunJpaEntity> findAllByWorkspaceId(UUID workspaceId);
    List<TestRunJpaEntity> findAllByOrganizationIdAndRepositoryId(UUID organizationId, UUID repositoryId);
    List<TestRunJpaEntity> findAllByWorkspaceIdAndRepositoryId(UUID workspaceId, UUID repositoryId);
    List<TestRunJpaEntity> findAllByOrganizationIdAndCommitSha(UUID organizationId, String commitSha);
    List<TestRunJpaEntity> findAllByWorkspaceIdAndCommitSha(UUID workspaceId, String commitSha);
    List<TestRunJpaEntity> findAllByOrganizationIdAndRepositoryIdAndPullRequestNumber(UUID organizationId, UUID repositoryId, Integer pullRequestNumber);
    List<TestRunJpaEntity> findAllByWorkspaceIdAndRepositoryIdAndPullRequestNumber(UUID workspaceId, UUID repositoryId, Integer pullRequestNumber);

    @Query("SELECT DISTINCT r.workspaceId FROM TestRunJpaEntity r WHERE r.workspaceId IS NOT NULL")
    List<UUID> findDistinctWorkspaceIds();
}
