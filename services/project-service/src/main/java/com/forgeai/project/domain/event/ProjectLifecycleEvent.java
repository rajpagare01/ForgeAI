package com.forgeai.project.domain.event;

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
public class ProjectLifecycleEvent implements DomainEvent {

    private String eventType; // PROJECT_UPDATED, PROJECT_DELETED, REQUIREMENT_UPDATED, REQUIREMENT_DELETED
    private String aggregateType; // PROJECT, REQUIREMENT
    private UUID aggregateUuid;
    private UUID projectId;
    private UUID workspaceId;
    private UUID organizationId;
    private UUID actorId;
    private String summary;

    @Builder.Default
    private Instant timestamp = Instant.now();

    @Override
    public String getEventType() {
        return eventType != null ? eventType : "PROJECT_UPDATED";
    }

    @Override
    public String getAggregateType() {
        return aggregateType != null ? aggregateType : "PROJECT";
    }

    @Override
    public String getAggregateId() {
        if (aggregateUuid != null) {
            return aggregateUuid.toString();
        }
        return projectId != null ? projectId.toString() : "";
    }
}
