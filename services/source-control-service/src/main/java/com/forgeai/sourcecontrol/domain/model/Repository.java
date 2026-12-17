package com.forgeai.sourcecontrol.domain.model;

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
public class Repository {
    private UUID id;
    private UUID organizationId;
    private UUID workspaceId;
    private String scope;
    @Builder.Default
    private String provider = "GITHUB";
    private Long githubRepoId;

    private Long installationId;
    private String name;
    private String fullName;
    private String defaultBranch;
    private Boolean isPrivate;
    private String latestObservedSha;
    private String latestIndexedSha;
    private RepositorySyncStatus syncStatus;
    private Instant lastSyncedAt;
    private String lastError;
    private String lastDeliveryId;
    private Instant createdAt;
    private Instant updatedAt;

    /**
     * Explicit connection sync outcome summary for UI and API callers:
     * {@code COMPLETED} only after verified sync completion, {@code PENDING} while
     * initial/deferred sync is in flight, and {@code FAILED} when sync failed.
     */
    public String getSyncOutcome() {
        if (syncStatus == null) {
            return "PENDING";
        }
        return switch (syncStatus) {
            case SYNCED -> "COMPLETED";
            case FAILED, INACCESSIBLE, DISCONNECTED -> "FAILED";
            case PENDING, SYNCING, STALE -> "PENDING";
        };
    }
}
