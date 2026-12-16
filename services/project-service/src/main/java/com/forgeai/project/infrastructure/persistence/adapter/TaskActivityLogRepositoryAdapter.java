package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.TaskActivityLog;
import com.forgeai.project.domain.repository.TaskActivityLogRepository;
import com.forgeai.project.infrastructure.persistence.entity.TaskActivityLogJpaEntity;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataTaskActivityLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class TaskActivityLogRepositoryAdapter implements TaskActivityLogRepository {

    private final SpringDataTaskActivityLogRepository springDataRepository;

    @Override
    public TaskActivityLog save(TaskActivityLog entry) {
        return EntityDomainMapper.toDomain(
                springDataRepository.saveAndFlush(EntityDomainMapper.toEntity(entry)));
    }

    @Override
    public List<TaskActivityLog> saveAll(List<TaskActivityLog> entries) {
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        List<TaskActivityLogJpaEntity> entities = entries.stream().map(EntityDomainMapper::toEntity).toList();
        return springDataRepository.saveAllAndFlush(entities).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public List<TaskActivityLog> findAllByTaskId(UUID taskId) {
        return springDataRepository.findAllByTaskIdOrderByCreatedAtDesc(taskId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public List<TaskActivityLog> findAllByProjectId(UUID projectId) {
        return springDataRepository.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }
}
