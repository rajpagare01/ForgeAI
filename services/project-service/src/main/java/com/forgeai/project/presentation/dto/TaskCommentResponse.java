package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.TaskComment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TaskCommentResponse(
        UUID id,
        UUID taskId,
        UUID projectId,
        UUID authorId,
        String authorName,
        String body,
        List<String> mentions,
        Instant createdAt,
        Instant updatedAt
) {
    public static TaskCommentResponse from(TaskComment comment, String authorName, List<String> mentions) {
        if (comment == null) return null;
        return new TaskCommentResponse(
                comment.getId(),
                comment.getTaskId(),
                comment.getProjectId(),
                comment.getAuthorId(),
                authorName,
                comment.getBody(),
                mentions != null ? mentions : List.of(),
                comment.getCreatedAt(),
                comment.getUpdatedAt()
        );
    }
}
