package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.infrastructure.persistence.entity.ProjectJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataProjectRepository extends JpaRepository<ProjectJpaEntity, UUID> {
    Optional<ProjectJpaEntity> findByIdAndDeletedAtIsNull(UUID id);
    Optional<ProjectJpaEntity> findByIdAndWorkspaceIdAndDeletedAtIsNull(UUID id, UUID workspaceId);
    Optional<ProjectJpaEntity> findByWorkspaceIdAndKeyAndDeletedAtIsNull(UUID workspaceId, String key);
    List<ProjectJpaEntity> findAllByWorkspaceIdAndDeletedAtIsNull(UUID workspaceId);
    boolean existsByWorkspaceIdAndKey(UUID workspaceId, String key);
    Optional<ProjectJpaEntity> findByIdAndOrganizationIdAndDeletedAtIsNull(UUID id, UUID organizationId);
    Optional<ProjectJpaEntity> findByOrganizationIdAndKeyAndDeletedAtIsNull(UUID organizationId, String key);
    List<ProjectJpaEntity> findAllByOrganizationIdAndDeletedAtIsNull(UUID organizationId);
    boolean existsByOrganizationIdAndKey(UUID organizationId, String key);
}
