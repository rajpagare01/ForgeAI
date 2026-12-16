package com.forgeai.testing.domain.repository;

import com.forgeai.testing.domain.model.TestPlan;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TestPlanRepository {
    TestPlan save(TestPlan plan);
    Optional<TestPlan> findByIdAndWorkspaceIdAndDeletedAtIsNull(UUID id, UUID workspaceId);
    List<TestPlan> findAllByWorkspaceIdAndDeletedAtIsNull(UUID workspaceId);
    List<TestPlan> findAllByWorkspaceIdAndProjectIdAndDeletedAtIsNull(UUID workspaceId, UUID projectId);
}
