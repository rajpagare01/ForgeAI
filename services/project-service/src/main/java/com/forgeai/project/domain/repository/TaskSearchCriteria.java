package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.model.TaskType;
import lombok.Builder;

import java.util.UUID;

@Builder
public record TaskSearchCriteria(
        UUID projectId,
        UUID organizationId,
        UUID workspaceId,
        String query,
        TaskStatus status,
        TaskPriority priority,
        TaskType taskType,
        UUID assigneeId,
        UUID labelId,
        UUID sprintId,
        Boolean backlogOnly,
        UUID milestoneId,
        UUID parentTaskId,
        Boolean overdue,
        String sortBy,
        String sortDir,
        Integer page,
        Integer size
) {
    public boolean hasFilters() {
        return (query != null && !query.isBlank())
                || priority != null
                || taskType != null
                || assigneeId != null
                || labelId != null
                || sprintId != null
                || Boolean.TRUE.equals(backlogOnly)
                || milestoneId != null
                || parentTaskId != null
                || Boolean.TRUE.equals(overdue)
                || (sortBy != null && !sortBy.isBlank())
                || page != null
                || size != null;
    }
}
