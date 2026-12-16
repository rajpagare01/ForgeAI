package com.forgeai.testing.infrastructure.persistence.adapter;

import com.forgeai.testing.domain.model.TestRetentionPolicy;
import com.forgeai.testing.domain.repository.TestRetentionPolicyRepository;
import com.forgeai.testing.infrastructure.persistence.entity.TestRetentionPolicyJpaEntity;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataTestRetentionPolicyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TestRetentionPolicyRepositoryAdapter implements TestRetentionPolicyRepository {

    private final SpringDataTestRetentionPolicyRepository jpaRepository;

    @Override
    public TestRetentionPolicy save(TestRetentionPolicy policy) {
        TestRetentionPolicyJpaEntity e = jpaRepository.findByWorkspaceId(policy.getWorkspaceId())
                .orElseGet(() -> TestRetentionPolicyJpaEntity.builder()
                        .workspaceId(policy.getWorkspaceId())
                        .organizationId(policy.getOrganizationId())
                        .scope(policy.getScope() != null ? policy.getScope()
                                : (policy.getOrganizationId() != null ? "ORGANIZATION" : "PERSONAL"))
                        .build());
        e.setRetainDays(policy.getRetainDays() != null ? policy.getRetainDays() : 90);
        e.setRetainArtifactsDays(policy.getRetainArtifactsDays() != null ? policy.getRetainArtifactsDays() : 30);
        e.setUpdatedAt(Instant.now());
        return toDomain(jpaRepository.saveAndFlush(e));
    }

    @Override
    public Optional<TestRetentionPolicy> findByWorkspaceId(UUID workspaceId) {
        return jpaRepository.findByWorkspaceId(workspaceId).map(this::toDomain);
    }

    @Override
    public List<TestRetentionPolicy> findAll() {
        return jpaRepository.findAll().stream().map(this::toDomain).toList();
    }

    private TestRetentionPolicy toDomain(TestRetentionPolicyJpaEntity e) {
        return TestRetentionPolicy.builder()
                .id(e.getId())
                .workspaceId(e.getWorkspaceId())
                .organizationId(e.getOrganizationId())
                .scope(e.getScope())
                .retainDays(e.getRetainDays())
                .retainArtifactsDays(e.getRetainArtifactsDays())
                .updatedAt(e.getUpdatedAt())
                .build();
    }
}
