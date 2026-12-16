package com.forgeai.testing.domain.model;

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
public class TestCaseQuarantine {
    private UUID id;
    private UUID workspaceId;
    private UUID organizationId;
    private String scope;
    private UUID testCaseId;
    private String reason;
    private String quarantinedBy;
    private Instant quarantinedAt;
    private Instant expiresAt;
    private boolean active;

    public boolean isCurrentlyActive(Instant now) {
        return active && (expiresAt == null || expiresAt.isAfter(now));
    }
}
