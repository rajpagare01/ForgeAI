package com.forgeai.project.domain.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TaskCommentedEvent implements DomainEvent {
    private UUID commentId;
    private UUID taskId;
    private UUID projectId;
    private UUID workspaceId;
    private UUID organizationId;
    private String taskKey;
    private UUID authorId;
    private List<String> mentions;

    @Builder.Default
    private Instant timestamp = Instant.now();

    @Override
    public String getEventType() {
        return "TASK_COMMENTED";
    }

    @Override
    public String getAggregateType() {
        return "TASK_COMMENT";
    }

    @Override
    public String getAggregateId() {
        return commentId != null ? commentId.toString() : "";
    }
}
