package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.ProjectLabel;
import com.forgeai.project.domain.repository.ProjectLabelRepository;
import com.forgeai.project.infrastructure.persistence.entity.ProjectLabelJpaEntity;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataProjectLabelRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class ProjectLabelRepositoryAdapter implements ProjectLabelRepository {

    private final SpringDataProjectLabelRepository springDataRepository;

    @Override
    public ProjectLabel save(ProjectLabel label) {
        ProjectLabelJpaEntity entity = EntityDomainMapper.toEntity(label);
        ProjectLabelJpaEntity saved = springDataRepository.saveAndFlush(entity);
        return EntityDomainMapper.toDomain(saved);
    }

    @Override
    public Optional<ProjectLabel> findById(UUID id) {
        return springDataRepository.findById(id).map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<ProjectLabel> findByProjectIdAndNameIgnoreCase(UUID projectId, String name) {
        return springDataRepository.findByProjectIdAndNameIgnoreCase(projectId, name)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public List<ProjectLabel> findAllByProjectId(UUID projectId) {
        return springDataRepository.findAllByProjectIdOrderByNameAsc(projectId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public List<ProjectLabel> findAllByProjectIdAndIdIn(UUID projectId, Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        return springDataRepository.findAllByProjectIdAndIdIn(projectId, ids).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public void deleteById(UUID id) {
        springDataRepository.deleteById(id);
    }
}
