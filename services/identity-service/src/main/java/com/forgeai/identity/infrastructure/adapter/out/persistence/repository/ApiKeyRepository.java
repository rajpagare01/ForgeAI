package com.forgeai.identity.infrastructure.adapter.out.persistence.repository;

import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.ApiKeyJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiKeyRepository extends JpaRepository<ApiKeyJpaEntity, UUID> {
    Optional<ApiKeyJpaEntity> findByKeyHash(String keyHash);
    List<ApiKeyJpaEntity> findByUserIdAndRevokedAtIsNullOrderByCreatedAtDesc(UUID userId);
    List<ApiKeyJpaEntity> findByOrganizationIdAndRevokedAtIsNullOrderByCreatedAtDesc(UUID organizationId);
    List<ApiKeyJpaEntity> findByWorkspaceIdAndRevokedAtIsNullOrderByCreatedAtDesc(UUID workspaceId);
    void deleteByOrganizationId(UUID organizationId);
}
