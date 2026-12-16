package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.DependencyType;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskDependency;
import com.forgeai.project.domain.model.TaskStatus;

import java.time.Instant;
import java.util.UUID;

public record TaskDependencyResponse(
        UUID id,
        UUID projectId,
        UUID sourceTaskId,
        String sourceTaskKey,
        String sourceTaskTitle,
        TaskStatus sourceTaskStatus,
        UUID targetTaskId,
        String targetTaskKey,
        String targetTaskTitle,
        TaskStatus targetTaskStatus,
        DependencyType dependencyType,
        UUID createdBy,
        Instant createdAt
) {
    public static TaskDependencyResponse from(TaskDependency dep, Task source, Task target) {
        if (dep == null) return null;
        return new TaskDependencyResponse(
                dep.getId(),
                dep.getProjectId(),
                dep.getSourceTaskId(),
                source != null ? source.getTaskKey() : null,
                source != null ? source.getTitle() : null,
                source != null ? source.getStatus() : null,
                dep.getTargetTaskId(),
                target != null ? target.getTaskKey() : null,
                target != null ? target.getTitle() : null,
                target != null ? target.getStatus() : null,
                dep.getDependencyType(),
                dep.getCreatedBy(),
                dep.getCreatedAt()
        );
    }
}
