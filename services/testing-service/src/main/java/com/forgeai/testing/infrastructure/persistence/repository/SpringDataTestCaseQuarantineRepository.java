package com.forgeai.testing.infrastructure.persistence.repository;

import com.forgeai.testing.infrastructure.persistence.entity.TestCaseQuarantineJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataTestCaseQuarantineRepository extends JpaRepository<TestCaseQuarantineJpaEntity, UUID> {
    Optional<TestCaseQuarantineJpaEntity> findFirstByWorkspaceIdAndTestCaseIdAndActiveTrueOrderByQuarantinedAtDesc(
            UUID workspaceId, UUID testCaseId);
    List<TestCaseQuarantineJpaEntity> findAllByWorkspaceIdAndActiveTrue(UUID workspaceId);
    List<TestCaseQuarantineJpaEntity> findAllByWorkspaceIdAndTestCaseIdInAndActiveTrue(
            UUID workspaceId, Collection<UUID> testCaseIds);
}
