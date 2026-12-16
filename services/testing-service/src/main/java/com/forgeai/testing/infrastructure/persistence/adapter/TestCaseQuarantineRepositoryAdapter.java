package com.forgeai.testing.infrastructure.persistence.adapter;

import com.forgeai.testing.domain.model.TestCaseQuarantine;
import com.forgeai.testing.domain.repository.TestCaseQuarantineRepository;
import com.forgeai.testing.infrastructure.persistence.entity.TestCaseQuarantineJpaEntity;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataTestCaseQuarantineRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TestCaseQuarantineRepositoryAdapter implements TestCaseQuarantineRepository {

    private final SpringDataTestCaseQuarantineRepository jpaRepository;

    @Override
    public TestCaseQuarantine save(TestCaseQuarantine quarantine) {
        TestCaseQuarantineJpaEntity entity = TestCaseQuarantineJpaEntity.builder()
                .id(quarantine.getId())
                .workspaceId(quarantine.getWorkspaceId())
                .organizationId(quarantine.getOrganizationId())
                .scope(quarantine.getScope() != null
                        ? quarantine.getScope()
                        : (quarantine.getOrganizationId() != null ? "ORGANIZATION" : "PERSONAL"))
                .testCaseId(quarantine.getTestCaseId())
                .reason(quarantine.getReason())
                .quarantinedBy(quarantine.getQuarantinedBy())
                .quarantinedAt(quarantine.getQuarantinedAt())
                .expiresAt(quarantine.getExpiresAt())
                .active(quarantine.isActive())
                .build();
        return toDomain(jpaRepository.saveAndFlush(entity));
    }

    @Override
    public Optional<TestCaseQuarantine> findActiveByWorkspaceIdAndTestCaseId(UUID workspaceId, UUID testCaseId) {
        return jpaRepository.findFirstByWorkspaceIdAndTestCaseIdAndActiveTrueOrderByQuarantinedAtDesc(
                workspaceId, testCaseId).map(this::toDomain);
    }

    @Override
    public List<TestCaseQuarantine> findAllActiveByWorkspaceId(UUID workspaceId) {
        return jpaRepository.findAllByWorkspaceIdAndActiveTrue(workspaceId).stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    public List<TestCaseQuarantine> findAllActiveByWorkspaceIdAndTestCaseIdIn(UUID workspaceId, Collection<UUID> testCaseIds) {
        if (testCaseIds == null || testCaseIds.isEmpty()) {
            return List.of();
        }
        return jpaRepository.findAllByWorkspaceIdAndTestCaseIdInAndActiveTrue(workspaceId, testCaseIds).stream()
                .map(this::toDomain)
                .toList();
    }

    private TestCaseQuarantine toDomain(TestCaseQuarantineJpaEntity e) {
        return TestCaseQuarantine.builder()
                .id(e.getId())
                .workspaceId(e.getWorkspaceId())
                .organizationId(e.getOrganizationId())
                .scope(e.getScope())
                .testCaseId(e.getTestCaseId())
                .reason(e.getReason())
                .quarantinedBy(e.getQuarantinedBy())
                .quarantinedAt(e.getQuarantinedAt())
                .expiresAt(e.getExpiresAt())
                .active(Boolean.TRUE.equals(e.getActive()))
                .build();
    }
}
