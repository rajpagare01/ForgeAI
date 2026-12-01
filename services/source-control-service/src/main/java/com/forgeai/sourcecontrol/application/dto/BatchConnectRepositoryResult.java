package com.forgeai.sourcecontrol.application.dto;

import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Per-repository result entry returned by batch repository connection so partial
 * batch imports can preserve and report each repository's connection and sync outcome
 * independently without masking successful links behind a single error.
 */
public record BatchConnectRepositoryResult(
        UUID id,
        UUID repositoryId,
        UUID organizationId,
        UUID workspaceId,
        String scope,
        Long githubRepoId,
        Long installationId,
        String name,
        String fullName,
        String defaultBranch,
        Boolean isPrivate,
        RepositorySyncStatus syncStatus,
        String syncOutcome,
        Instant lastSyncedAt,
        String lastError,
        String outcome,
        boolean connected,
        int httpStatus,
        String message
) {
    public static BatchConnectRepositoryResult fromConnected(Repository repo) {
        RepositorySyncStatus status = repo.getSyncStatus();
        String itemOutcome;
        String itemMessage;
        if (status == RepositorySyncStatus.SYNCED) {
            itemOutcome = "CONNECTED_SYNCED";
            itemMessage = "Connected and synchronized";
        } else if (status == RepositorySyncStatus.FAILED
                || status == RepositorySyncStatus.INACCESSIBLE
                || status == RepositorySyncStatus.DISCONNECTED) {
            itemOutcome = "CONNECTED_SYNC_FAILED";
            itemMessage = (repo.getLastError() != null && !repo.getLastError().isBlank())
                    ? "Connected, but synchronization failed: " + repo.getLastError()
                    : "Connected, but synchronization failed";
        } else {
            itemOutcome = "CONNECTED_PENDING";
            itemMessage = (repo.getLastError() != null && !repo.getLastError().isBlank())
                    ? "Connected; synchronization pending: " + repo.getLastError()
                    : "Connected; initial synchronization pending";
        }

        return new BatchConnectRepositoryResult(
                repo.getId(),
                repo.getId(),
                repo.getOrganizationId(),
                repo.getWorkspaceId(),
                repo.getScope(),
                repo.getGithubRepoId(),
                repo.getInstallationId(),
                repo.getName(),
                repo.getFullName(),
                repo.getDefaultBranch(),
                repo.getIsPrivate(),
                repo.getSyncStatus(),
                repo.getSyncOutcome(),
                repo.getLastSyncedAt(),
                repo.getLastError(),
                itemOutcome,
                true,
                200,
                itemMessage
        );
    }

    public static BatchConnectRepositoryResult rejected(String fullName, int httpStatus, String reason) {
        String safeReason = (reason != null && !reason.isBlank())
                ? reason.trim()
                : "Repository connection rejected";
        return new BatchConnectRepositoryResult(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                fullName,
                null,
                null,
                null,
                "REJECTED",
                null,
                safeReason,
                "REJECTED",
                false,
                httpStatus,
                safeReason
        );
    }
}
