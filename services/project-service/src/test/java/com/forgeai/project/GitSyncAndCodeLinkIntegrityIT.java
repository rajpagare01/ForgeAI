package com.forgeai.project;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.application.command.CreateProjectCommand;
import com.forgeai.project.application.command.CreateTaskCommand;
import com.forgeai.project.application.command.LinkCodeArtifactCommand;
import com.forgeai.project.application.service.GitTaskReferenceMatcher;
import com.forgeai.project.domain.event.CommitCreatedEvent;
import com.forgeai.project.domain.event.EventEnvelope;
import com.forgeai.project.domain.event.PullRequestOpenedEvent;
import com.forgeai.project.domain.model.CodeLink;
import com.forgeai.project.domain.model.CodeLinkType;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.repository.CodeLinkRepository;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.client.SourceControlClient;
import com.forgeai.project.infrastructure.client.dto.RemoteMemberAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteRepositoryDto;
import com.forgeai.project.infrastructure.persistence.entity.WorkspaceJpaEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataOutboxEventRepository;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import com.forgeai.project.presentation.dto.CreateProjectRepositoryLinkRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GitSyncAndCodeLinkIntegrityIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private CodeLinkRepository codeLinkRepository;

    @Autowired
    private SpringDataOutboxEventRepository outboxEventRepository;

    @Autowired
    private SpringDataWorkspaceRepository workspaceRepository;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @MockBean
    private IdentityServiceClient identityServiceClient;

    @MockBean
    private SourceControlClient sourceControlClient;

    private UUID orgId;
    private UUID userId;
    private UUID repoA;
    private UUID repoB;
    private UUID projectId;

    @BeforeEach
    void setUp() throws Exception {
        orgId = UUID.randomUUID();
        userId = UUID.randomUUID();
        repoA = UUID.randomUUID();
        repoB = UUID.randomUUID();

        workspaceRepository.saveAndFlush(WorkspaceJpaEntity.builder()
                .id(orgId)
                .type("ORGANIZATION")
                .ownerUserId(userId)
                .organizationId(orgId)
                .name("FQA Org")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());

        when(identityServiceClient.getOrganizationAssignmentContext(any(), any(), any(), any()))
                .thenAnswer(inv -> new RemoteOrganizationAssignmentContextDto(
                        inv.getArgument(0),
                        inv.getArgument(3),
                        true,
                        new RemoteMemberAssignmentContextDto(
                                inv.getArgument(1), "dev", "dev@forge.ai", "Dev", "User", "Dev User",
                                "ACTIVE", true, "ACTIVE", "DEVELOPER", null, true,
                                Set.of("PROJECT_READ", "PROJECT_UPDATE"), false, true, true, false),
                        null));

        when(sourceControlClient.getRepository(orgId, repoA)).thenReturn(Optional.of(
                RemoteRepositoryDto.builder().id(repoA).organizationId(orgId).name("repo-a").fullName("org/repo-a").build()));
        when(sourceControlClient.getRepository(orgId, repoB)).thenReturn(Optional.of(
                RemoteRepositoryDto.builder().id(repoB).organizationId(orgId).name("repo-b").fullName("org/repo-b").build()));

        String projJson = mockMvc.perform(post("/api/v1/projects")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateProjectCommand("FQA Project", "FQA", "Desc", orgId, null))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        projectId = UUID.fromString(objectMapper.readTree(projJson).get("id").asText());

        for (UUID repoId : List.of(repoA, repoB)) {
            mockMvc.perform(post("/api/v1/projects/" + projectId + "/repositories")
                            .header("X-Org-Id", orgId.toString())
                            .header("X-User-Id", userId.toString())
                            .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateProjectRepositoryLinkRequest(
                                    repoId, repoId.equals(repoA) ? "org/repo-a" : "org/repo-b"))))
                    .andExpect(status().isCreated());
        }
    }

    private Task createTask(String key) throws Exception {
        String json = mockMvc.perform(post("/api/v1/projects/" + projectId + "/tasks")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTaskCommand(null, key, "Title " + key, "Desc", TaskPriority.MEDIUM, null))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readValue(json, Task.class);
    }

    @Test
    @DisplayName("Finding 8: Exact token matching ignores FQA-1010 for FQA-101 while allowing branch tokens like feat/FQA-101-login")
    void exactTokenMatchingRejectsSubstringTaskCollisions() throws Exception {
        Task task101 = createTask("FQA-101");
        Task task1010 = createTask("FQA-1010");

        Map<String, Object> syncPayload = Map.of("activities", List.of(Map.of(
                "sha", "1111111111111111111111111111111111111111",
                "message", "fix FQA-1010 edge case",
                "branch", "feat/FQA-1010-fix",
                "repositoryId", repoA.toString()
        )));

        mockMvc.perform(post("/api/v1/projects/" + projectId + "/sync-git-activity")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(syncPayload)))
                .andExpect(status().isOk());

        assertThat(codeLinkRepository.findAllByTaskId(task101.getId())).isEmpty();
        assertThat(taskRepository.findById(task101.getId()).orElseThrow().getStatus()).isEqualTo(TaskStatus.TODO);

        assertThat(codeLinkRepository.findAllByTaskId(task1010.getId())).hasSize(1);
        assertThat(taskRepository.findById(task1010.getId()).orElseThrow().getStatus()).isEqualTo(TaskStatus.DONE);

        assertThat(GitTaskReferenceMatcher.containsExactKey("feat/FQA-101-login", "FQA-101")).isTrue();
        assertThat(GitTaskReferenceMatcher.containsExactKey("feat/FQA-101-2", "FQA-101")).isFalse();
    }

    @Test
    @DisplayName("Finding 9: Completion keywords only close the explicitly targeted task and emit outbox events")
    void completionKeywordsScopeOnlyToReferencedTasksAcrossSyncAndConsumer() throws Exception {
        Task task101 = createTask("FQA-101");
        Task task102 = createTask("FQA-102");
        Task task103 = createTask("FQA-103");
        Task task104 = createTask("FQA-104");

        long outboxBefore = outboxEventRepository.count();

        // Sync-git-activity with "Fixes FQA-101, related to FQA-102"
        Map<String, Object> syncPayload = Map.of("activities", List.of(Map.of(
                "sha", "2222222222222222222222222222222222222222",
                "message", "Fixes FQA-101, related to FQA-102",
                "branch", "fix/FQA-101",
                "repositoryId", repoA.toString()
        )));

        mockMvc.perform(post("/api/v1/projects/" + projectId + "/sync-git-activity")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(syncPayload)))
                .andExpect(status().isOk());

        assertThat(taskRepository.findById(task101.getId()).orElseThrow().getStatus()).isEqualTo(TaskStatus.DONE);
        assertThat(taskRepository.findById(task102.getId()).orElseThrow().getStatus()).isEqualTo(TaskStatus.IN_PROGRESS);
        assertThat(outboxEventRepository.count()).isGreaterThan(outboxBefore);

        // Consumer event: PullRequestOpenedEvent with "Resolves FQA-103; refs FQA-104"
        eventPublisher.publishEvent(EventEnvelope.from(PullRequestOpenedEvent.builder()
                .pullRequestId(UUID.randomUUID())
                .organizationId(orgId)
                .repositoryId(repoA)
                .githubPrId(444L)
                .number(44)
                .title("Resolves FQA-103; refs FQA-104")
                .body("Fixes FQA-103 and touches FQA-104")
                .sourceBranch("feat/FQA-103")
                .targetBranch("main")
                .authorGithubId("dev")
                .timestamp(Instant.now())
                .build(), "trace-finding9-pr"));

        assertThat(taskRepository.findById(task103.getId()).orElseThrow().getStatus()).isEqualTo(TaskStatus.DONE);
        assertThat(taskRepository.findById(task104.getId()).orElseThrow().getStatus()).isEqualTo(TaskStatus.IN_REVIEW);

        // Consumer commit: "Fix typo in README; refs FQA-104" must not mark FQA-104 DONE
        eventPublisher.publishEvent(EventEnvelope.from(CommitCreatedEvent.builder()
                .commitId(UUID.randomUUID())
                .organizationId(orgId)
                .repositoryId(repoA)
                .sha("3333333333333333333333333333333333333333")
                .message("Fix typo in README; refs FQA-104")
                .committedAt(Instant.now())
                .timestamp(Instant.now())
                .build(), "trace-finding9-commit"));
        assertThat(taskRepository.findById(task104.getId()).orElseThrow().getStatus()).isEqualTo(TaskStatus.IN_REVIEW);
    }

    @Test
    @DisplayName("Finding 11: PR-#12 from two linked repositories creates two distinct code_links while repeated syncs stay idempotent")
    void identicalExternalRefAcrossTwoLinkedReposCoexistsIdempotently() throws Exception {
        Task task201 = createTask("FQA-201");

        // Link PR-#12 from repoA and repoB via manual endpoint
        mockMvc.perform(post("/api/v1/tasks/" + task201.getId() + "/links")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LinkCodeArtifactCommand(
                                CodeLinkType.PULL_REQUEST, "PR-#12", repoA, "MANUAL"))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/tasks/" + task201.getId() + "/links")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LinkCodeArtifactCommand(
                                CodeLinkType.PULL_REQUEST, "PR-#12", repoB, "MANUAL"))))
                .andExpect(status().isCreated());

        // Same repo + ref returns 409 Conflict
        mockMvc.perform(post("/api/v1/tasks/" + task201.getId() + "/links")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LinkCodeArtifactCommand(
                                CodeLinkType.PULL_REQUEST, "PR-#12", repoA, "MANUAL"))))
                .andExpect(status().isConflict());

        // Sync same PR-#12 again across both repos stays idempotent with count = 2
        Map<String, Object> syncPayload = Map.of("activities", List.of(
                Map.of("message", "Work FQA-201", "prNumber", 12, "repositoryId", repoA.toString()),
                Map.of("message", "Work FQA-201", "prNumber", 12, "repositoryId", repoB.toString())
        ));
        mockMvc.perform(post("/api/v1/projects/" + projectId + "/sync-git-activity")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(syncPayload)))
                .andExpect(status().isOk());

        List<CodeLink> links = codeLinkRepository.findAllByTaskId(task201.getId());
        assertThat(links).hasSize(2);
        assertThat(links).extracting(CodeLink::getRepositoryId).containsExactlyInAnyOrder(repoA, repoB);
    }
}
