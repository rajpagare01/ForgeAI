package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.TaskActivityLog;

import java.time.Instant;
import java.util.UUID;

public record TaskActivityLogResponse(
        UUID id,
        UUID taskId,
        UUID projectId,
        UUID actorId,
        String actorName,
        String action,
        String fieldName,
        String oldValue,
        String newValue,
        Instant createdAt
) {
    public static TaskActivityLogResponse from(TaskActivityLog entry, String actorName) {
        if (entry == null) return null;
        return new TaskActivityLogResponse(
                entry.getId(),
                entry.getTaskId(),
                entry.getProjectId(),
                entry.getActorId(),
                actorName,
                entry.getAction(),
                entry.getFieldName(),
                entry.getOldValue(),
                entry.getNewValue(),
                entry.getCreatedAt()
        );
    }
}
