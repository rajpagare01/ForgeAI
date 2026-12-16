package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.ProjectWorkflowColumn;
import com.forgeai.project.domain.model.TaskStatus;

import java.time.Instant;
import java.util.UUID;

public record WorkflowColumnResponse(
        UUID id,
        UUID projectId,
        TaskStatus statusKey,
        String displayName,
        int position,
        Integer wipLimit,
        boolean isTerminal,
        long currentCount,
        boolean wipExceeded,
        Instant updatedAt
) {
    public static WorkflowColumnResponse from(ProjectWorkflowColumn col, long currentCount) {
        if (col == null) return null;
        boolean exceeded = col.getWipLimit() != null && currentCount > col.getWipLimit();
        return new WorkflowColumnResponse(
                col.getId(),
                col.getProjectId(),
                col.getStatusKey(),
                col.getDisplayName(),
                col.getPosition(),
                col.getWipLimit(),
                col.isTerminal(),
                currentCount,
                exceeded,
                col.getUpdatedAt()
        );
    }
}
