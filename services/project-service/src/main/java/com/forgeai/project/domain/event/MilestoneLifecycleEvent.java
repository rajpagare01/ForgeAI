package com.forgeai.project.domain.event;

import com.forgeai.project.domain.model.MilestoneStatus;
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
public class MilestoneLifecycleEvent implements DomainEvent {
    private String eventType;
    private UUID milestoneId;
    private UUID projectId;
    private UUID workspaceId;
    private UUID organizationId;
    private String title;
    private MilestoneStatus status;
    private UUID actorId;

    @Builder.Default
    private Instant timestamp = Instant.now();

    @Override
    public String getEventType() {
        return eventType != null ? eventType : "MILESTONE_UPDATED";
    }

    @Override
    public String getAggregateType() {
        return "MILESTONE";
    }

    @Override
    public String getAggregateId() {
        return milestoneId != null ? milestoneId.toString() : "";
    }
}
