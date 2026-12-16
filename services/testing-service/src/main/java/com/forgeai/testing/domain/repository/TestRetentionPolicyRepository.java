package com.forgeai.testing.domain.repository;

import com.forgeai.testing.domain.model.TestRetentionPolicy;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TestRetentionPolicyRepository {
    TestRetentionPolicy save(TestRetentionPolicy policy);
    Optional<TestRetentionPolicy> findByWorkspaceId(UUID workspaceId);
    List<TestRetentionPolicy> findAll();
}
