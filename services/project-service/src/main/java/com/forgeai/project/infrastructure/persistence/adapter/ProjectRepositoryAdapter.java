package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.ProjectStatus;
import com.forgeai.project.domain.repository.ProjectRepository;
import com.forgeai.project.infrastructure.persistence.entity.ProjectJpaEntity;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class ProjectRepositoryAdapter implements ProjectRepository {

    private final SpringDataProjectRepository springDataRepository;

    @Override
    public Project save(Project project) {
        if (project.getId() != null) {
            Optional<ProjectJpaEntity> existingOpt = springDataRepository.findById(project.getId());
            if (existingOpt.isPresent()) {
                ProjectJpaEntity existing = existingOpt.get();
                existing.setName(project.getName());
                existing.setDescription(project.getDescription());
                existing.setStatus(project.getStatus() != null ? project.getStatus() : ProjectStatus.ACTIVE);
                existing.setTeamId(project.getTeamId());
                existing.setDeletedAt(project.getDeletedAt());
                existing.setArchivedAt(project.getArchivedAt());
                existing.setUpdatedAt(project.getUpdatedAt() != null ? project.getUpdatedAt() : Instant.now());
                ProjectJpaEntity saved = springDataRepository.saveAndFlush(existing);
                return EntityDomainMapper.toDomain(saved);
            }
        }
        ProjectJpaEntity entity = EntityDomainMapper.toEntity(project);
        ProjectJpaEntity saved = springDataRepository.saveAndFlush(entity);
        return EntityDomainMapper.toDomain(saved);
    }

    @Override
    public Optional<Project> findById(UUID id) {
        return springDataRepository.findByIdAndDeletedAtIsNull(id).map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<Project> findByIdAndWorkspaceId(UUID id, UUID workspaceId) {
        return springDataRepository.findByIdAndWorkspaceIdAndDeletedAtIsNull(id, workspaceId)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<Project> findByWorkspaceIdAndKey(UUID workspaceId, String key) {
        return springDataRepository.findByWorkspaceIdAndKeyAndDeletedAtIsNull(workspaceId, key)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public List<Project> findAllByWorkspaceId(UUID workspaceId) {
        return springDataRepository.findAllByWorkspaceIdAndDeletedAtIsNull(workspaceId).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public boolean existsByWorkspaceIdAndKey(UUID workspaceId, String key) {
        return springDataRepository.existsByWorkspaceIdAndKey(workspaceId, key);
    }

    @Override
    public Optional<Project> findByIdAndOrganizationId(UUID id, UUID organizationId) {
        return springDataRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(id, organizationId)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<Project> findByOrganizationIdAndKey(UUID organizationId, String key) {
        return springDataRepository.findByOrganizationIdAndKeyAndDeletedAtIsNull(organizationId, key)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public List<Project> findAllByOrganizationId(UUID organizationId) {
        return springDataRepository.findAllByOrganizationIdAndDeletedAtIsNull(organizationId).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public boolean existsByOrganizationIdAndKey(UUID organizationId, String key) {
        return springDataRepository.existsByOrganizationIdAndKey(organizationId, key);
    }
}
