package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.ProjectRepositoryLink;
import com.forgeai.project.infrastructure.client.dto.RemoteRepositoryDto;

import java.time.Instant;
import java.util.UUID;

public record ProjectRepositoryLinkDto(
        UUID id,
        UUID organizationId,
        UUID projectId,
        UUID repositoryId,
        String repositoryName,
        Instant createdAt,
        String syncStatus,
        Instant lastSyncedAt,
        String lastError
) {
    public ProjectRepositoryLinkDto(
            UUID id,
            UUID organizationId,
            UUID projectId,
            UUID repositoryId,
            String repositoryName,
            Instant createdAt
    ) {
        this(id, organizationId, projectId, repositoryId, repositoryName, createdAt, null, null, null);
    }

    public static ProjectRepositoryLinkDto from(ProjectRepositoryLink link) {
        return from(link, null);
    }

    public static ProjectRepositoryLinkDto from(ProjectRepositoryLink link, RemoteRepositoryDto remoteRepo) {
        return new ProjectRepositoryLinkDto(
                link.getId(),
                link.getOrganizationId(),
                link.getProjectId(),
                link.getRepositoryId(),
                link.getRepositoryName(),
                link.getCreatedAt(),
                remoteRepo != null ? remoteRepo.getSyncStatus() : null,
                remoteRepo != null ? remoteRepo.getLastSyncedAt() : null,
                remoteRepo != null ? remoteRepo.getLastError() : null
        );
    }
}
