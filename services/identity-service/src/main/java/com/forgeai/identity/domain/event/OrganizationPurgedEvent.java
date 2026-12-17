package com.forgeai.identity.domain.event;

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
@com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
public class OrganizationPurgedEvent implements DomainEvent {

    private UUID organizationId;
    private UUID workspaceId;
    private String slug;
    private UUID actorUserId;

    @Builder.Default
    private Instant timestamp = Instant.now();

    @Override
    public String getEventType() {
        return "ORGANIZATION_PURGED";
    }

    @Override
    public String getAggregateType() {
        return "ORGANIZATION";
    }

    @Override
    public String getAggregateId() {
        return organizationId != null ? organizationId.toString() : "";
    }
}
