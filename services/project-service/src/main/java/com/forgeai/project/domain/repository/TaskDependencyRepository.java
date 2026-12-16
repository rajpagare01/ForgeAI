package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.DependencyType;
import com.forgeai.project.domain.model.TaskDependency;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskDependencyRepository {
    TaskDependency save(TaskDependency dependency);
    Optional<TaskDependency> findById(UUID id);
    List<TaskDependency> findAllByTaskId(UUID taskId);
    List<TaskDependency> findAllByProjectId(UUID projectId);
    boolean existsBySourceTaskIdAndTargetTaskIdAndDependencyType(UUID sourceTaskId, UUID targetTaskId, DependencyType dependencyType);
    void deleteById(UUID id);
}
