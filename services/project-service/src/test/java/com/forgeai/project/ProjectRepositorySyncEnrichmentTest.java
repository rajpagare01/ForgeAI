package com.forgeai.project;

import com.forgeai.project.application.service.TraceabilityAggregationService;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.ProjectRepositoryLink;
import com.forgeai.project.domain.repository.*;
import com.forgeai.project.infrastructure.client.AiServiceClient;
import com.forgeai.project.infrastructure.client.SourceControlClient;
import com.forgeai.project.infrastructure.client.TestingServiceClient;
import com.forgeai.project.infrastructure.client.dto.RemoteRepositoryDto;
import com.forgeai.project.infrastructure.persistence.entity.WorkspaceJpaEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import com.forgeai.project.presentation.dto.ProjectRepositoryLinkDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectRepositorySyncEnrichmentTest {

    @Mock private ProjectRepository projectRepository;
    @Mock private RequirementRepository requirementRepository;
    @Mock private TaskRepository taskRepository;
    @Mock private CodeLinkRepository codeLinkRepository;
    @Mock private ProjectRepositoryLinkRepository projectRepositoryLinkRepository;
    @Mock private TraceabilityLinkRepository traceabilityLinkRepository;
    @Mock private TraceabilitySnapshotRepository traceabilitySnapshotRepository;
    @Mock private SpringDataWorkspaceRepository workspaceRepository;
    @Mock private SourceControlClient sourceControlClient;
    @Mock private TestingServiceClient testingServiceClient;
    @Mock private AiServiceClient aiServiceClient;

    @Test
    @DisplayName("Bug 2: listProjectRepositories enriches authoritative syncStatus when available and leaves null when unavailable")
    void listProjectRepositoriesEnrichesAuthoritativeSyncStatus() {
        TraceabilityAggregationService service = new TraceabilityAggregationService(
                projectRepository, requirementRepository, taskRepository, codeLinkRepository,
                projectRepositoryLinkRepository, traceabilityLinkRepository, traceabilitySnapshotRepository,
                workspaceRepository, sourceControlClient, testingServiceClient, aiServiceClient, new ObjectMapper()
        );

        UUID userId = UUID.randomUUID();
        UUID wsId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID syncedRepoId = UUID.randomUUID();
        UUID failedRepoId = UUID.randomUUID();
        UUID missingRepoId = UUID.randomUUID();

        when(projectRepository.findById(projectId)).thenReturn(Optional.of(Project.builder()
                .id(projectId)
                .workspaceId(wsId)
                .organizationId(null)
                .key("AGM")
                .name("Alpha Governance Matrix")
                .build()));
        when(workspaceRepository.findById(wsId)).thenReturn(Optional.of(WorkspaceJpaEntity.builder()
                .id(wsId)
                .type("PERSONAL")
                .ownerUserId(userId)
                .name("Personal Workspace")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build()));
        when(projectRepositoryLinkRepository.findByProjectId(projectId)).thenReturn(List.of(
                ProjectRepositoryLink.builder().id(UUID.randomUUID()).projectId(projectId).workspaceId(wsId)
                        .repositoryId(syncedRepoId).repositoryName("alice/synced-repo").createdAt(Instant.now()).build(),
                ProjectRepositoryLink.builder().id(UUID.randomUUID()).projectId(projectId).workspaceId(wsId)
                        .repositoryId(failedRepoId).repositoryName("alice/failed-repo").createdAt(Instant.now()).build(),
                ProjectRepositoryLink.builder().id(UUID.randomUUID()).projectId(projectId).workspaceId(wsId)
                        .repositoryId(missingRepoId).repositoryName("alice/orphaned-repo").createdAt(Instant.now()).build()
        ));
        when(sourceControlClient.listRepositories(wsId, null)).thenReturn(List.of(
                RemoteRepositoryDto.builder().id(syncedRepoId).fullName("alice/synced-repo").syncStatus("SYNCED").build(),
                RemoteRepositoryDto.builder().id(failedRepoId).fullName("alice/failed-repo")
                        .syncStatus("FAILED").lastError("Commit sync returned HTTP 409").build()
        ));

        List<ProjectRepositoryLinkDto> links = service.listProjectRepositories(null, projectId, userId);
        assertThat(links).hasSize(3);
        assertThat(links.get(0).syncStatus()).isEqualTo("SYNCED");
        assertThat(links.get(1).syncStatus()).isEqualTo("FAILED");
        assertThat(links.get(1).lastError()).isEqualTo("Commit sync returned HTTP 409");
        assertThat(links.get(2).syncStatus()).isNull();
    }
}
