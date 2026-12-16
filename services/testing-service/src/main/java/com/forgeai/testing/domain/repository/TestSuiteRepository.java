package com.forgeai.testing.domain.repository;

import com.forgeai.testing.domain.model.TestSuite;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TestSuiteRepository {
    TestSuite save(TestSuite suite);
    Optional<TestSuite> findByIdAndOrganizationId(UUID id, UUID organizationId);
    Optional<TestSuite> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    Optional<TestSuite> findActiveByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<TestSuite> findAllActiveByWorkspaceId(UUID workspaceId);
    List<TestSuite> findAllActiveByWorkspaceIdAndRepositoryId(UUID workspaceId, UUID repositoryId);
    List<TestSuite> findAllByIdInAndWorkspaceId(Collection<UUID> ids, UUID workspaceId);
    Optional<TestSuite> findByOrganizationIdAndRepositoryIdAndName(UUID organizationId, UUID repositoryId, String name);
    Optional<TestSuite> findByWorkspaceIdAndRepositoryIdAndName(UUID workspaceId, UUID repositoryId, String name);
}
