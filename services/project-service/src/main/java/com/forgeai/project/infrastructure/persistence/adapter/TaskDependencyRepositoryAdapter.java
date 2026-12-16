package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.DependencyType;
import com.forgeai.project.domain.model.TaskDependency;
import com.forgeai.project.domain.repository.TaskDependencyRepository;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataTaskDependencyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class TaskDependencyRepositoryAdapter implements TaskDependencyRepository {

    private final SpringDataTaskDependencyRepository springDataRepository;

    @Override
    public TaskDependency save(TaskDependency dependency) {
        return EntityDomainMapper.toDomain(
                springDataRepository.saveAndFlush(EntityDomainMapper.toEntity(dependency)));
    }

    @Override
    public Optional<TaskDependency> findById(UUID id) {
        return springDataRepository.findById(id).map(EntityDomainMapper::toDomain);
    }

    @Override
    public List<TaskDependency> findAllByTaskId(UUID taskId) {
        return springDataRepository.findAllInvolvingTask(taskId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public List<TaskDependency> findAllByProjectId(UUID projectId) {
        return springDataRepository.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public boolean existsBySourceTaskIdAndTargetTaskIdAndDependencyType(
            UUID sourceTaskId, UUID targetTaskId, DependencyType dependencyType) {
        return springDataRepository.existsBySourceTaskIdAndTargetTaskIdAndDependencyType(
                sourceTaskId, targetTaskId, dependencyType);
    }

    @Override
    public void deleteById(UUID id) {
        springDataRepository.deleteById(id);
    }
}
