package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.TaskAttachment;

import java.time.Instant;
import java.util.UUID;

public record TaskAttachmentResponse(
        UUID id,
        UUID taskId,
        UUID projectId,
        UUID uploadedBy,
        String uploaderName,
        String fileName,
        String contentType,
        Long sizeBytes,
        String downloadUrl,
        Instant createdAt
) {
    public static TaskAttachmentResponse from(TaskAttachment attachment, String uploaderName) {
        if (attachment == null) return null;
        return new TaskAttachmentResponse(
                attachment.getId(),
                attachment.getTaskId(),
                attachment.getProjectId(),
                attachment.getUploadedBy(),
                uploaderName,
                attachment.getFileName(),
                attachment.getContentType(),
                attachment.getSizeBytes(),
                "/api/v1/tasks/" + attachment.getTaskId() + "/attachments/" + attachment.getId() + "/download",
                attachment.getCreatedAt()
        );
    }
}
