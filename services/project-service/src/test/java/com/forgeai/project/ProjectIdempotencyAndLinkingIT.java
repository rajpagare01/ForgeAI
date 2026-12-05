package com.forgeai.project;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.application.command.CreateProjectCommand;
import com.forgeai.project.application.command.CreateRequirementCommand;
import com.forgeai.project.application.command.CreateTaskCommand;
import com.forgeai.project.application.command.LinkCodeArtifactCommand;
import com.forgeai.project.domain.model.CodeLinkType;
import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.repository.CodeLinkRepository;
import com.forgeai.project.domain.repository.ProjectRepository;
import com.forgeai.project.domain.repository.ProjectRepositoryLinkRepository;
import com.forgeai.project.domain.repository.RequirementRepository;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.client.SourceControlClient;
import com.forgeai.project.infrastructure.client.dto.RemoteMemberAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteRepositoryDto;
import com.forgeai.project.infrastructure.persistence.entity.WorkspaceJpaEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import com.forgeai.project.presentation.dto.CreateProjectRepositoryLinkRequest;
import com.forgeai.project.presentation.dto.ProjectRepositoryLinkDto;
import com.forgeai.project.presentation.dto.ProjectResponse;
import com.forgeai.project.presentation.dto.RequirementResponse;
import com.forgeai.project.presentation.dto.TaskResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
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
class ProjectIdempotencyAndLinkingIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private RequirementRepository requirementRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private ProjectRepositoryLinkRepository projectRepositoryLinkRepository;

    @Autowired
    private CodeLinkRepository codeLinkRepository;

    @Autowired
    private SpringDataWorkspaceRepository workspaceRepository;

    @MockBean
    private IdentityServiceClient identityServiceClient;

    @MockBean
    private SourceControlClient sourceControlClient;

    @BeforeEach
    void stubClients() {
        when(identityServiceClient.getOrganizationAssignmentContext(any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    UUID orgId = inv.getArgument(0);
                    UUID actorId = inv.getArgument(1);
                    UUID teamId = inv.getArgument(3);
                    RemoteMemberAssignmentContextDto actor = new RemoteMemberAssignmentContextDto(
                            actorId, "pm", "pm@forge.ai", "Pat", "Manager", "Pat Manager",
                            "ACTIVE", true, "ACTIVE", "PROJECT_MANAGER", null, false,
                            Set.of("PROJECT_READ", "PROJECT_CREATE", "PROJECT_UPDATE", "TASK_ASSIGN"),
                            true, true, true, true);
                    return new RemoteOrganizationAssignmentContextDto(orgId, teamId, true, actor, null);
                });
        when(identityServiceClient.getUserAssignmentProfile(any()))
                .thenAnswer(inv -> {
                    UUID userId = inv.getArgument(0);
                    return new RemoteMemberAssignmentContextDto(
                            userId, "solo", "solo@forge.ai", "Solo", "Owner", "Solo Owner",
                            "ACTIVE", false, null, "OWNER", null, false,
                            Set.of(), true, true, true, true);
                });
    }

    @Test
    @DisplayName("Idempotency-Key replays saved project, repo link, requirement, and task across timeout retries without duplicates")
    void idempotencyKeyReplaysWithoutDuplicatesAcrossEndpoints() throws Exception {
        UUID personalWsId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID repoId = UUID.randomUUID();

        workspaceRepository.saveAndFlush(WorkspaceJpaEntity.builder()
                .id(personalWsId)
                .type("PERSONAL")
                .ownerUserId(ownerId)
                .organizationId(null)
                .name("Solo Workspace")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());

        when(sourceControlClient.getRepository(personalWsId, null, repoId)).thenReturn(Optional.of(
                RemoteRepositoryDto.builder()
                        .id(repoId)
                        .name("ForgeAI")
                        .fullName("rajpagare01/ForgeAI")
                        .build()));

        // 1. Create Project retry with same Idempotency-Key (simulating timeout after server save)
        CreateProjectCommand projCmd = new CreateProjectCommand("Idem Project", "IDEMP1", "Desc", personalWsId, null);
        String projKey = "idem-proj-" + UUID.randomUUID();

        String projJson1 = mockMvc.perform(post("/api/v1/projects")
                        .header("X-User-Id", ownerId.toString())
                        .header("Idempotency-Key", projKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(projCmd)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String projJson2 = mockMvc.perform(post("/api/v1/projects")
                        .header("X-User-Id", ownerId.toString())
                        .header("Idempotency-Key", projKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(projCmd)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        ProjectResponse proj1 = objectMapper.readValue(projJson1, ProjectResponse.class);
        ProjectResponse proj2 = objectMapper.readValue(projJson2, ProjectResponse.class);
        assertThat(proj2.id()).isEqualTo(proj1.id());
        assertThat(projectRepository.findAllByWorkspaceId(personalWsId)).hasSize(1);

        // 2. Link repository retry with same Idempotency-Key in personal workspace -> single link, replays cleanly
        CreateProjectRepositoryLinkRequest linkReq = new CreateProjectRepositoryLinkRequest(repoId, "rajpagare01/ForgeAI");
        String linkKey = "idem-link-" + UUID.randomUUID();

        String linkJson1 = mockMvc.perform(post("/api/v1/projects/" + proj1.id() + "/repositories")
                        .header("X-User-Id", ownerId.toString())
                        .header("X-Workspace-Id", personalWsId.toString())
                        .header("Idempotency-Key", linkKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(linkReq)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String linkJson2 = mockMvc.perform(post("/api/v1/projects/" + proj1.id() + "/repositories")
                        .header("X-User-Id", ownerId.toString())
                        .header("X-Workspace-Id", personalWsId.toString())
                        .header("Idempotency-Key", linkKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(linkReq)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        ProjectRepositoryLinkDto link1 = objectMapper.readValue(linkJson1, ProjectRepositoryLinkDto.class);
        ProjectRepositoryLinkDto link2 = objectMapper.readValue(linkJson2, ProjectRepositoryLinkDto.class);
        assertThat(link2.id()).isEqualTo(link1.id());
        assertThat(projectRepositoryLinkRepository.findByProjectId(proj1.id())).hasSize(1);

        // 3. Create Requirement retry with same Idempotency-Key -> single requirement
        CreateRequirementCommand reqCmd = new CreateRequirementCommand("REQ-IDEM-1", "Idempotent Spec", "Details");
        String reqKey = "idem-req-" + UUID.randomUUID();

        String reqJson1 = mockMvc.perform(post("/api/v1/projects/" + proj1.id() + "/requirements")
                        .header("X-User-Id", ownerId.toString())
                        .header("Idempotency-Key", reqKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reqCmd)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String reqJson2 = mockMvc.perform(post("/api/v1/projects/" + proj1.id() + "/requirements")
                        .header("X-User-Id", ownerId.toString())
                        .header("Idempotency-Key", reqKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reqCmd)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        RequirementResponse req1 = objectMapper.readValue(reqJson1, RequirementResponse.class);
        RequirementResponse req2 = objectMapper.readValue(reqJson2, RequirementResponse.class);
        assertThat(req2.id()).isEqualTo(req1.id());
        assertThat(requirementRepository.findAllByProjectId(proj1.id())).hasSize(1);

        // Reusing same Idempotency-Key with mutated payload returns 409 Conflict
        mockMvc.perform(post("/api/v1/projects/" + proj1.id() + "/requirements")
                        .header("X-User-Id", ownerId.toString())
                        .header("Idempotency-Key", reqKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateRequirementCommand("REQ-IDEM-2", "Other", "Diff"))))
                .andExpect(status().isConflict());

        // 4. Create Task retry with same Idempotency-Key -> single task; lowercase duplicate without key -> 409
        CreateTaskCommand taskCmd = new CreateTaskCommand(req1.id(), "IDEMP1-101", "Idempotent Task", "Desc", TaskPriority.HIGH, null);
        String taskKey = "idem-task-" + UUID.randomUUID();

        String taskJson1 = mockMvc.perform(post("/api/v1/projects/" + proj1.id() + "/tasks")
                        .header("X-User-Id", ownerId.toString())
                        .header("Idempotency-Key", taskKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(taskCmd)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String taskJson2 = mockMvc.perform(post("/api/v1/projects/" + proj1.id() + "/tasks")
                        .header("X-User-Id", ownerId.toString())
                        .header("Idempotency-Key", taskKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(taskCmd)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        TaskResponse task1 = objectMapper.readValue(taskJson1, TaskResponse.class);
        TaskResponse task2 = objectMapper.readValue(taskJson2, TaskResponse.class);
        assertThat(task2.id()).isEqualTo(task1.id());
        assertThat(taskRepository.findAllByProjectId(proj1.id())).hasSize(1);

        // Lowercase key matching persisted uppercase key without Idempotency-Key returns clean 409 (not 500)
        CreateTaskCommand dupLowerTaskCmd = new CreateTaskCommand(req1.id(), "idemp1-101", "Duplicate lowercase", "Desc", TaskPriority.HIGH, null);
        mockMvc.perform(post("/api/v1/projects/" + proj1.id() + "/tasks")
                        .header("X-User-Id", ownerId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dupLowerTaskCmd)))
                .andExpect(status().isConflict());

        // 5. Bug 2 backend enforcement: unlinked or missing repository cannot be attached via task code link or sync-git-activity,
        // and linkRepository cannot bypass workspace validation via client-supplied repositoryName
        UUID unrelatedRepoId = UUID.randomUUID();
        when(sourceControlClient.getRepository(personalWsId, null, unrelatedRepoId)).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/v1/projects/" + proj1.id() + "/repositories")
                        .header("X-User-Id", ownerId.toString())
                        .header("X-Workspace-Id", personalWsId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateProjectRepositoryLinkRequest(unrelatedRepoId, "spoofed/devcommand"))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/tasks/" + task1.id() + "/links")
                        .header("X-User-Id", ownerId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LinkCodeArtifactCommand(
                                CodeLinkType.COMMIT, "abc1234", unrelatedRepoId, "MANUAL"))))
                .andExpect(status().isForbidden());
        assertThat(codeLinkRepository.findAllByTaskId(task1.id())).isEmpty();

        mockMvc.perform(post("/api/v1/projects/" + proj1.id() + "/sync-git-activity")
                        .header("X-User-Id", ownerId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"activities\":[{\"sha\":\"abc1234\",\"message\":\"IDEMP1-101 fix\",\"branch\":\"feature\",\"repositoryId\":\""
                                + unrelatedRepoId + "\"}]}"))
                .andExpect(status().isForbidden());
        assertThat(codeLinkRepository.findAllByTaskId(task1.id())).isEmpty();
    }
}
