package com.forgeai.testing.infrastructure.persistence.adapter;

import com.forgeai.testing.domain.model.QualityGatePolicy;
import com.forgeai.testing.domain.repository.QualityGatePolicyRepository;
import com.forgeai.testing.infrastructure.persistence.entity.QualityGatePolicyJpaEntity;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataQualityGatePolicyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class QualityGatePolicyRepositoryAdapter implements QualityGatePolicyRepository {

    private final SpringDataQualityGatePolicyRepository jpaRepository;

    @Override
    public QualityGatePolicy save(QualityGatePolicy policy) {
        if (policy.getId() != null) {
            Optional<QualityGatePolicyJpaEntity> existingOpt = jpaRepository.findById(policy.getId());
            if (existingOpt.isPresent()) {
                QualityGatePolicyJpaEntity e = existingOpt.get();
                e.setProjectId(policy.getProjectId());
                e.setName(policy.getName());
                e.setMinPassRatePct(policy.getMinPassRatePct());
                e.setMinLineCoveragePct(policy.getMinLineCoveragePct());
                e.setMaxCoverageDropPct(policy.getMaxCoverageDropPct());
                e.setFailOnNewRegressions(policy.isFailOnNewRegressions());
                e.setIgnoreQuarantinedFlaky(policy.isIgnoreQuarantinedFlaky());
                e.setActive(policy.isActive());
                e.setUpdatedAt(Instant.now());
                return toDomain(jpaRepository.saveAndFlush(e));
            }
        }
        QualityGatePolicyJpaEntity e = QualityGatePolicyJpaEntity.builder()
                .workspaceId(policy.getWorkspaceId())
                .organizationId(policy.getOrganizationId())
                .scope(policy.getScope() != null ? policy.getScope()
                        : (policy.getOrganizationId() != null ? "ORGANIZATION" : "PERSONAL"))
                .projectId(policy.getProjectId())
                .name(policy.getName())
                .minPassRatePct(policy.getMinPassRatePct())
                .minLineCoveragePct(policy.getMinLineCoveragePct())
                .maxCoverageDropPct(policy.getMaxCoverageDropPct())
                .failOnNewRegressions(policy.isFailOnNewRegressions())
                .ignoreQuarantinedFlaky(policy.isIgnoreQuarantinedFlaky())
                .active(policy.isActive())
                .createdAt(policy.getCreatedAt())
                .updatedAt(policy.getUpdatedAt())
                .build();
        return toDomain(jpaRepository.saveAndFlush(e));
    }

    @Override
    public Optional<QualityGatePolicy> findByIdAndWorkspaceId(UUID id, UUID workspaceId) {
        return jpaRepository.findByIdAndWorkspaceId(id, workspaceId).map(this::toDomain);
    }

    @Override
    public List<QualityGatePolicy> findAllByWorkspaceId(UUID workspaceId) {
        return jpaRepository.findAllByWorkspaceIdOrderByCreatedAtDesc(workspaceId).stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    public List<QualityGatePolicy> findAllActiveByWorkspaceId(UUID workspaceId) {
        return jpaRepository.findAllByWorkspaceIdAndActiveTrueOrderByCreatedAtDesc(workspaceId).stream()
                .map(this::toDomain)
                .toList();
    }

    private QualityGatePolicy toDomain(QualityGatePolicyJpaEntity e) {
        return QualityGatePolicy.builder()
                .id(e.getId())
                .workspaceId(e.getWorkspaceId())
                .organizationId(e.getOrganizationId())
                .scope(e.getScope())
                .projectId(e.getProjectId())
                .name(e.getName())
                .minPassRatePct(e.getMinPassRatePct())
                .minLineCoveragePct(e.getMinLineCoveragePct())
                .maxCoverageDropPct(e.getMaxCoverageDropPct())
                .failOnNewRegressions(Boolean.TRUE.equals(e.getFailOnNewRegressions()))
                .ignoreQuarantinedFlaky(Boolean.TRUE.equals(e.getIgnoreQuarantinedFlaky()))
                .active(Boolean.TRUE.equals(e.getActive()))
                .createdAt(e.getCreatedAt())
                .updatedAt(e.getUpdatedAt())
                .build();
    }
}
