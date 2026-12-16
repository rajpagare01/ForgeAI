package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.TaskWatcher;

import java.time.Instant;
import java.util.UUID;

public record TaskWatcherResponse(
        UUID taskId,
        UUID userId,
        String displayName,
        Instant createdAt
) {
    public static TaskWatcherResponse from(TaskWatcher watcher, String displayName) {
        if (watcher == null) return null;
        return new TaskWatcherResponse(
                watcher.getTaskId(),
                watcher.getUserId(),
                displayName,
                watcher.getCreatedAt()
        );
    }
}
