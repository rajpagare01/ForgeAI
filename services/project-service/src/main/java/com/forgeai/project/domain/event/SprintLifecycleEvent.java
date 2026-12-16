package com.forgeai.project.domain.event;

import com.forgeai.project.domain.model.SprintStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SprintLifecycleEvent implements DomainEvent {
    private String eventType;
    private UUID sprintId;
    private UUID projectId;
    private UUID workspaceId;
    private UUID organizationId;
    private String sprintName;
    private SprintStatus status;
    private UUID nextSprintId;
    private Integer rolledOverCount;
    private UUID actorId;

    @Builder.Default
    private Instant timestamp = Instant.now();

    @Override
    public String getEventType() {
        return eventType != null ? eventType : "SPRINT_UPDATED";
    }

    @Override
    public String getAggregateType() {
        return "SPRINT";
    }

    @Override
    public String getAggregateId() {
        return sprintId != null ? sprintId.toString() : "";
    }
}
