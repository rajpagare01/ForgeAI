package com.forgeai.testing.infrastructure.persistence.repository;

import com.forgeai.testing.infrastructure.persistence.entity.TestRetentionPolicyJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SpringDataTestRetentionPolicyRepository extends JpaRepository<TestRetentionPolicyJpaEntity, UUID> {
    Optional<TestRetentionPolicyJpaEntity> findByWorkspaceId(UUID workspaceId);
}
