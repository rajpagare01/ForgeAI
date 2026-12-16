package com.forgeai.testing.infrastructure.persistence.repository;

import com.forgeai.testing.infrastructure.persistence.entity.TestResultJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataTestResultRepository extends JpaRepository<TestResultJpaEntity, UUID>, JpaSpecificationExecutor<TestResultJpaEntity> {
    List<TestResultJpaEntity> findAllByOrganizationIdAndTestRunId(UUID organizationId, UUID testRunId);
    List<TestResultJpaEntity> findAllByWorkspaceIdAndTestRunId(UUID workspaceId, UUID testRunId);
    Optional<TestResultJpaEntity> findByWorkspaceIdAndTestRunIdAndTestCaseId(UUID workspaceId, UUID testRunId, UUID testCaseId);
    List<TestResultJpaEntity> findAllByOrganizationIdAndTestCaseId(UUID organizationId, UUID testCaseId);
    List<TestResultJpaEntity> findAllByWorkspaceIdAndTestCaseId(UUID workspaceId, UUID testCaseId);
    List<TestResultJpaEntity> findAllByWorkspaceId(UUID workspaceId);

    @Modifying
    @Query("DELETE FROM TestResultJpaEntity r WHERE r.workspaceId = :workspaceId AND r.createdAt < :cutoff")
    int deleteByWorkspaceIdAndCreatedAtBefore(@Param("workspaceId") UUID workspaceId, @Param("cutoff") Instant cutoff);

    @Query("""
        SELECT r FROM TestResultJpaEntity r
        WHERE r.workspaceId = :workspaceId
          AND r.testCaseId = :testCaseId
        ORDER BY r.createdAt DESC
        LIMIT 1
    """)
    List<TestResultJpaEntity> findLatestByTestCaseId(@Param("workspaceId") UUID workspaceId,
                                                    @Param("testCaseId") UUID testCaseId);
}
