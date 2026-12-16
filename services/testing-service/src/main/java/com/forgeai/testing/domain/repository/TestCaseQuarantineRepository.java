package com.forgeai.testing.domain.repository;

import com.forgeai.testing.domain.model.TestCaseQuarantine;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TestCaseQuarantineRepository {
    TestCaseQuarantine save(TestCaseQuarantine quarantine);
    Optional<TestCaseQuarantine> findActiveByWorkspaceIdAndTestCaseId(UUID workspaceId, UUID testCaseId);
    List<TestCaseQuarantine> findAllActiveByWorkspaceId(UUID workspaceId);
    List<TestCaseQuarantine> findAllActiveByWorkspaceIdAndTestCaseIdIn(UUID workspaceId, Collection<UUID> testCaseIds);
}
