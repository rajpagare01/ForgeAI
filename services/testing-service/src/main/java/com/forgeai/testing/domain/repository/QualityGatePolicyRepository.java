package com.forgeai.testing.domain.repository;

import com.forgeai.testing.domain.model.QualityGatePolicy;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QualityGatePolicyRepository {
    QualityGatePolicy save(QualityGatePolicy policy);
    Optional<QualityGatePolicy> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<QualityGatePolicy> findAllByWorkspaceId(UUID workspaceId);
    List<QualityGatePolicy> findAllActiveByWorkspaceId(UUID workspaceId);
}
