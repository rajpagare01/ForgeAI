package com.forgeai.testing.infrastructure.persistence.repository;

import com.forgeai.testing.infrastructure.persistence.entity.TestCaseJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataTestCaseRepository extends JpaRepository<TestCaseJpaEntity, UUID> {
    Optional<TestCaseJpaEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);
    Optional<TestCaseJpaEntity> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    Optional<TestCaseJpaEntity> findByIdAndWorkspaceIdAndDeletedAtIsNull(UUID id, UUID workspaceId);
    List<TestCaseJpaEntity> findAllByIdInAndWorkspaceId(Collection<UUID> ids, UUID workspaceId);
    Optional<TestCaseJpaEntity> findBySuiteIdAndNameAndClassnameAndDeletedAtIsNull(UUID suiteId, String name, String classname);
    List<TestCaseJpaEntity> findAllBySuiteIdAndDeletedAtIsNull(UUID suiteId);
    List<TestCaseJpaEntity> findAllByWorkspaceIdAndDeletedAtIsNull(UUID workspaceId);
    List<TestCaseJpaEntity> findAllBySuiteIdAndWorkspaceIdAndDeletedAtIsNull(UUID suiteId, UUID workspaceId);
    List<TestCaseJpaEntity> findAllBySuiteIdInAndWorkspaceIdAndDeletedAtIsNull(Collection<UUID> suiteIds, UUID workspaceId);
    List<TestCaseJpaEntity> findAllByOrganizationIdAndRequirementKeyAndDeletedAtIsNull(UUID organizationId, String requirementKey);
    List<TestCaseJpaEntity> findAllByWorkspaceIdAndRequirementKeyAndDeletedAtIsNull(UUID workspaceId, String requirementKey);
}
