package com.forgeai.project;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.application.command.AssignTaskCommand;
import com.forgeai.project.application.command.CreateProjectCommand;
import com.forgeai.project.application.command.CreateRequirementCommand;
import com.forgeai.project.application.command.CreateTaskCommand;
import com.forgeai.project.application.command.UpdateTaskStatusCommand;
import com.forgeai.project.application.service.TaskApplicationService;
import com.forgeai.project.domain.exception.MembershipVerificationException;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.repository.RequirementRepository;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.client.dto.RemoteMemberAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentContextDto;
import com.forgeai.project.infrastructure.persistence.entity.WorkspaceJpaEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataOutboxEventRepository;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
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
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProjectWriteAuthorizationSecurityIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private RequirementRepository requirementRepository;

    @Autowired
    private SpringDataOutboxEventRepository outboxEventRepository;

    @Autowired
    private SpringDataWorkspaceRepository workspaceRepository;

    @MockBean
    private IdentityServiceClient identityServiceClient;

    private UUID orgId;
    private UUID teamId;
    private UUID orgWorkspaceId;
    private UUID personalWorkspaceId;

    private UUID pmId;
    private UUID devId;
    private UUID viewerId;
    private UUID revokedId;
    private UUID outsiderId;
    private UUID personalOwnerId;

    @BeforeEach
    void setUp() {
        orgId = UUID.randomUUID();
        teamId = UUID.randomUUID();
        orgWorkspaceId = orgId;
        personalWorkspaceId = UUID.randomUUID();

        pmId = UUID.randomUUID();
        devId = UUID.randomUUID();
        viewerId = UUID.randomUUID();
        revokedId = UUID.randomUUID();
        outsiderId = UUID.randomUUID();
        personalOwnerId = UUID.randomUUID();

        workspaceRepository.saveAndFlush(WorkspaceJpaEntity.builder()
                .id(orgWorkspaceId)
                .type("ORGANIZATION")
                .ownerUserId(pmId)
                .organizationId(orgId)
                .name("Core Org Workspace")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());

        workspaceRepository.saveAndFlush(WorkspaceJpaEntity.builder()
                .id(personalWorkspaceId)
                .type("PERSONAL")
                .ownerUserId(personalOwnerId)
                .organizationId(null)
                .name("Solo Personal Workspace")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());
    }

    private RemoteOrganizationAssignmentContextDto orgCtx(
            UUID actorId,
            boolean activeOrgMember,
            String membershipStatus,
            String roleName,
            boolean canAssignTasks,
            boolean canCreateTasks,
            UUID resolvedTeamId) {
        RemoteMemberAssignmentContextDto actor = new RemoteMemberAssignmentContextDto(
                actorId,
                roleName.toLowerCase(),
                roleName.toLowerCase() + "@forge.ai",
                roleName,
                "User",
                roleName + " User",
                "ACTIVE",
                activeOrgMember,
                membershipStatus,
                roleName,
                null,
                true,
                Set.of("PROJECT_READ"),
                canAssignTasks,
                canCreateTasks,
                canCreateTasks,
                canAssignTasks
        );
        return new RemoteOrganizationAssignmentContextDto(orgId, resolvedTeamId, true, actor, null);
    }

    @Test
    @DisplayName("Findings 1 & 2: Viewer, revoked, outsider, and missing actor get 403 with zero DB/outbox writes; Dev can edit work without assign permission; 503 fails closed before idempotency replay")
    void enforcesWriteAuthorizationAcrossTaskStatusRequirementsAndIdempotencyReplay() throws Exception {
        doReturn(orgCtx(pmId, true, "ACTIVE", "PROJECT_MANAGER", true, true, teamId))
                .when(identityServiceClient).getOrganizationAssignmentContext(eq(orgId), eq(pmId), isNull(), eq(teamId));
        doReturn(orgCtx(devId, true, "ACTIVE", "DEVELOPER", false, true, teamId))
                .when(identityServiceClient).getOrganizationAssignmentContext(eq(orgId), eq(devId), any(), eq(teamId));
        doReturn(orgCtx(viewerId, true, "ACTIVE", "VIEWER", false, false, teamId))
                .when(identityServiceClient).getOrganizationAssignmentContext(eq(orgId), eq(viewerId), isNull(), eq(teamId));
        doReturn(orgCtx(revokedId, false, "REMOVED", "DEVELOPER", false, false, teamId))
                .when(identityServiceClient).getOrganizationAssignmentContext(eq(orgId), eq(revokedId), isNull(), eq(teamId));
        doReturn(orgCtx(outsiderId, false, null, "OUTSIDER", false, false, teamId))
                .when(identityServiceClient).getOrganizationAssignmentContext(eq(orgId), eq(outsiderId), isNull(), eq(teamId));

        CreateProjectCommand projCmd = new CreateProjectCommand("Team Auth Project", "TAUTH", "Desc", orgWorkspaceId, teamId);
        String projJson = mockMvc.perform(post("/api/v1/projects")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(projCmd)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID projectId = UUID.fromString(objectMapper.readTree(projJson).get("id").asText());

        String reqKey = "idem-req-auth-" + UUID.randomUUID();
        CreateRequirementCommand reqCmd = new CreateRequirementCommand("REQ-AUTH-1", "Authorized Spec", "Details");
        mockMvc.perform(post("/api/v1/projects/" + projectId + "/requirements")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", devId.toString())
                        .header("Idempotency-Key", reqKey)
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reqCmd)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.identifier").value("REQ-AUTH-1"));

        String taskJson = mockMvc.perform(post("/api/v1/projects/" + projectId + "/tasks")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", devId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTaskCommand(
                                null, "TAUTH-101", "Work Item", "Desc", TaskPriority.HIGH, null))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(objectMapper.readTree(taskJson).get("id").asText());

        // Verify persisted teamId was forwarded to IdentityServiceClient
        verify(identityServiceClient, org.mockito.Mockito.atLeastOnce())
                .getOrganizationAssignmentContext(orgId, devId, null, teamId);

        long reqCountBefore = requirementRepository.findAllByProjectId(projectId).size();
        long outboxCountBefore = outboxEventRepository.count();

        // 1. Viewer rejected on PATCH /tasks/{id}/status with 403, zero DB & outbox mutation
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/status")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", viewerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.DONE, null))))
                .andExpect(status().isForbidden());
        assertThat(taskRepository.findById(taskId).orElseThrow().getStatus()).isEqualTo(TaskStatus.TODO);
        assertThat(outboxEventRepository.count()).isEqualTo(outboxCountBefore);

        // 2. Viewer rejected on POST /projects/{id}/requirements (including replay of PM/Dev Idempotency-Key!) -> 403
        mockMvc.perform(post("/api/v1/projects/" + projectId + "/requirements")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", viewerId.toString())
                        .header("Idempotency-Key", reqKey)
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reqCmd)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/projects/" + projectId + "/requirements")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", viewerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateRequirementCommand("REQ-VIEWER", "No", "No"))))
                .andExpect(status().isForbidden());
        assertThat(requirementRepository.findAllByProjectId(projectId)).hasSize((int) reqCountBefore);

        // 3. Revoked, outsider, and missing actor cannot write either
        for (UUID badActor : new UUID[]{revokedId, outsiderId}) {
            mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/status")
                            .header("X-Org-Id", orgId.toString())
                            .header("X-User-Id", badActor.toString())
                            .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.IN_PROGRESS, null))))
                    .andExpect(status().isForbidden());

            mockMvc.perform(post("/api/v1/projects/" + projectId + "/requirements")
                            .header("X-Org-Id", orgId.toString())
                            .header("X-User-Id", badActor.toString())
                            .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateRequirementCommand("REQ-BAD", "No", "No"))))
                    .andExpect(status().isForbidden());
        }

        // Missing actor (no X-User-Id) -> 403
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/status")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.IN_PROGRESS, null))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/projects/" + projectId + "/requirements")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateRequirementCommand("REQ-NO-ACTOR", "No", "No"))))
                .andExpect(status().isForbidden());

        assertThat(taskRepository.findById(taskId).orElseThrow().getStatus()).isEqualTo(TaskStatus.TODO);
        assertThat(outboxEventRepository.count()).isEqualTo(outboxCountBefore);

        // 4. Developer with PROJECT_UPDATE (canCreateTasks=true, canAssignTasks=false) can update status, but still cannot assign
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/status")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", devId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.DONE, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"));
        assertThat(taskRepository.findById(taskId).orElseThrow().getStatus()).isEqualTo(TaskStatus.DONE);

        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/assignee")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", devId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(pmId))))
                .andExpect(status().isForbidden());

        // 5. Membership verification outage -> 503 BEFORE write or idempotency cache replay; state preserved
        doThrow(new MembershipVerificationException("Identity service offline"))
                .when(identityServiceClient).getOrganizationAssignmentContext(eq(orgId), eq(pmId), isNull(), eq(teamId));

        mockMvc.perform(post("/api/v1/projects/" + projectId + "/requirements")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("Idempotency-Key", reqKey)
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reqCmd)))
                .andExpect(status().isServiceUnavailable());

        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/status")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.IN_PROGRESS, null))))
                .andExpect(status().isServiceUnavailable());
        assertThat(taskRepository.findById(taskId).orElseThrow().getStatus()).isEqualTo(TaskStatus.DONE);

        // 6. Personal workspace owner retains full write access; outsider receives 403
        String soloProjJson = mockMvc.perform(post("/api/v1/projects")
                        .header("X-User-Id", personalOwnerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateProjectCommand(
                                "Solo Project", "SOLO1", "Desc", personalWorkspaceId, null))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID soloProjId = UUID.fromString(objectMapper.readTree(soloProjJson).get("id").asText());

        mockMvc.perform(post("/api/v1/projects/" + soloProjId + "/requirements")
                        .header("X-User-Id", personalOwnerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateRequirementCommand("REQ-SOLO", "Solo Req", "Desc"))))
                .andExpect(status().isCreated());

        String soloTaskJson = mockMvc.perform(post("/api/v1/projects/" + soloProjId + "/tasks")
                        .header("X-User-Id", personalOwnerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTaskCommand(
                                null, "SOLO1-1", "Solo Task", "Desc", TaskPriority.LOW, null))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID soloTaskId = UUID.fromString(objectMapper.readTree(soloTaskJson).get("id").asText());

        mockMvc.perform(patch("/api/v1/tasks/" + soloTaskId + "/status")
                        .header("X-User-Id", personalOwnerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.DONE, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"));

        mockMvc.perform(post("/api/v1/projects/" + soloProjId + "/requirements")
                        .header("X-User-Id", outsiderId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateRequirementCommand("REQ-INTRUDER", "No", "No"))))
                .andExpect(status().isForbidden());

        // Unit check: static verifyProjectWriteAccess fails closed when IdentityServiceClient is null on org project
        Project orgProj = Project.builder()
                .id(projectId)
                .organizationId(orgId)
                .workspaceId(orgWorkspaceId)
                .teamId(teamId)
                .name("Team Auth Project")
                .key("TAUTH")
                .build();
        assertThatThrownBy(() -> TaskApplicationService.verifyProjectWriteAccess(orgProj, pmId, workspaceRepository, null))
                .isInstanceOf(MembershipVerificationException.class);
    }
}
