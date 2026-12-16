package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.Requirement;
import com.forgeai.project.domain.model.RequirementStatus;
import com.forgeai.project.domain.repository.RequirementRepository;
import com.forgeai.project.infrastructure.persistence.entity.RequirementJpaEntity;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataRequirementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class RequirementRepositoryAdapter implements RequirementRepository {

    private final SpringDataRequirementRepository springDataRepository;

    @Override
    public Requirement save(Requirement requirement) {
        if (requirement.getId() != null) {
            Optional<RequirementJpaEntity> existingOpt = springDataRepository.findById(requirement.getId());
            if (existingOpt.isPresent()) {
                RequirementJpaEntity existing = existingOpt.get();
                existing.setTitle(requirement.getTitle());
                existing.setDescription(requirement.getDescription());
                existing.setStatus(requirement.getStatus() != null ? requirement.getStatus() : RequirementStatus.DRAFT);
                existing.setDeletedAt(requirement.getDeletedAt());
                existing.setArchivedAt(requirement.getArchivedAt());
                existing.setUpdatedAt(requirement.getUpdatedAt() != null ? requirement.getUpdatedAt() : Instant.now());
                RequirementJpaEntity saved = springDataRepository.saveAndFlush(existing);
                return EntityDomainMapper.toDomain(saved);
            }
        }
        RequirementJpaEntity entity = EntityDomainMapper.toEntity(requirement);
        RequirementJpaEntity saved = springDataRepository.saveAndFlush(entity);
        return EntityDomainMapper.toDomain(saved);
    }

    @Override
    public Optional<Requirement> findById(UUID id) {
        return springDataRepository.findByIdAndDeletedAtIsNull(id).map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<Requirement> findByIdAndOrganizationId(UUID id, UUID organizationId) {
        return springDataRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(id, organizationId)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<Requirement> findByProjectIdAndIdentifier(UUID projectId, String identifier) {
        return springDataRepository.findByProjectIdAndIdentifierAndDeletedAtIsNull(projectId, identifier)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public List<Requirement> findAllByProjectId(UUID projectId) {
        return springDataRepository.findAllByProjectIdAndDeletedAtIsNull(projectId).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Requirement> findAllByOrganizationIdAndProjectId(UUID organizationId, UUID projectId) {
        return springDataRepository.findAllByOrganizationIdAndProjectIdAndDeletedAtIsNull(organizationId, projectId).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Requirement> findAllByProjectIdIn(Collection<UUID> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) return List.of();
        return springDataRepository.findAllByProjectIdInAndDeletedAtIsNull(projectIds).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Requirement> findAllByOrganizationIdAndProjectIdIn(UUID organizationId, Collection<UUID> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) return List.of();
        return springDataRepository.findAllByOrganizationIdAndProjectIdInAndDeletedAtIsNull(organizationId, projectIds).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public boolean existsByProjectIdAndIdentifier(UUID projectId, String identifier) {
        return springDataRepository.existsByProjectIdAndIdentifier(projectId, identifier);
    }
}
