package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.infrastructure.persistence.entity.RequirementJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataRequirementRepository extends JpaRepository<RequirementJpaEntity, UUID> {
    Optional<RequirementJpaEntity> findByIdAndDeletedAtIsNull(UUID id);
    Optional<RequirementJpaEntity> findByIdAndOrganizationIdAndDeletedAtIsNull(UUID id, UUID organizationId);
    Optional<RequirementJpaEntity> findByProjectIdAndIdentifierAndDeletedAtIsNull(UUID projectId, String identifier);
    List<RequirementJpaEntity> findAllByProjectIdAndDeletedAtIsNull(UUID projectId);
    List<RequirementJpaEntity> findAllByOrganizationIdAndProjectIdAndDeletedAtIsNull(UUID organizationId, UUID projectId);
    List<RequirementJpaEntity> findAllByProjectIdInAndDeletedAtIsNull(Collection<UUID> projectIds);
    List<RequirementJpaEntity> findAllByOrganizationIdAndProjectIdInAndDeletedAtIsNull(UUID organizationId, Collection<UUID> projectIds);
    boolean existsByProjectIdAndIdentifier(UUID projectId, String identifier);
}
