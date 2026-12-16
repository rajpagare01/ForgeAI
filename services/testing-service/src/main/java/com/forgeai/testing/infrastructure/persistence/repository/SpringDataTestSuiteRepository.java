package com.forgeai.testing.infrastructure.persistence.repository;

import com.forgeai.testing.infrastructure.persistence.entity.TestSuiteJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataTestSuiteRepository extends JpaRepository<TestSuiteJpaEntity, UUID> {
    Optional<TestSuiteJpaEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);
    Optional<TestSuiteJpaEntity> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    Optional<TestSuiteJpaEntity> findByIdAndWorkspaceIdAndDeletedAtIsNull(UUID id, UUID workspaceId);
    List<TestSuiteJpaEntity> findAllByWorkspaceIdAndDeletedAtIsNull(UUID workspaceId);
    List<TestSuiteJpaEntity> findAllByWorkspaceIdAndRepositoryIdAndDeletedAtIsNull(UUID workspaceId, UUID repositoryId);
    List<TestSuiteJpaEntity> findAllByIdInAndWorkspaceIdAndDeletedAtIsNull(Collection<UUID> ids, UUID workspaceId);
    Optional<TestSuiteJpaEntity> findByOrganizationIdAndRepositoryIdAndNameAndDeletedAtIsNull(UUID organizationId, UUID repositoryId, String name);
    Optional<TestSuiteJpaEntity> findByWorkspaceIdAndRepositoryIdAndNameAndDeletedAtIsNull(UUID workspaceId, UUID repositoryId, String name);
}
