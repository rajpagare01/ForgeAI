package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.ProjectWorkflowColumn;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.repository.ProjectWorkflowColumnRepository;
import com.forgeai.project.infrastructure.persistence.entity.ProjectWorkflowColumnJpaEntity;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataProjectWorkflowColumnRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class ProjectWorkflowColumnRepositoryAdapter implements ProjectWorkflowColumnRepository {

    private final SpringDataProjectWorkflowColumnRepository springDataRepository;

    @Override
    public List<ProjectWorkflowColumn> saveAll(List<ProjectWorkflowColumn> columns) {
        if (columns == null || columns.isEmpty()) {
            return List.of();
        }
        List<ProjectWorkflowColumnJpaEntity> toSave = new ArrayList<>(columns.size());
        Instant now = Instant.now();
        for (ProjectWorkflowColumn col : columns) {
            if (col.getId() != null) {
                Optional<ProjectWorkflowColumnJpaEntity> existingOpt = springDataRepository.findById(col.getId());
                if (existingOpt.isPresent()) {
                    ProjectWorkflowColumnJpaEntity existing = existingOpt.get();
                    existing.setDisplayName(col.getDisplayName());
                    existing.setPosition(col.getPosition());
                    existing.setWipLimit(col.getWipLimit());
                    existing.setTerminal(col.isTerminal());
                    existing.setUpdatedAt(col.getUpdatedAt() != null ? col.getUpdatedAt() : now);
                    toSave.add(existing);
                    continue;
                }
            }
            toSave.add(EntityDomainMapper.toEntity(col));
        }
        return springDataRepository.saveAllAndFlush(toSave).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public List<ProjectWorkflowColumn> findAllByProjectId(UUID projectId) {
        return springDataRepository.findAllByProjectIdOrderByPositionAsc(projectId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public Optional<ProjectWorkflowColumn> findByProjectIdAndStatusKey(UUID projectId, TaskStatus statusKey) {
        return springDataRepository.findByProjectIdAndStatusKey(projectId, statusKey)
                .map(EntityDomainMapper::toDomain);
    }
}
