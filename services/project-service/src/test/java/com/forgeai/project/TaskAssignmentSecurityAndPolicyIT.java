package com.forgeai.project;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.application.command.AssignTaskCommand;
import com.forgeai.project.application.command.CreateProjectCommand;
import com.forgeai.project.application.command.CreateTaskCommand;
import com.forgeai.project.domain.exception.MembershipVerificationException;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.UserDirectory;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.domain.repository.UserDirectoryRepository;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.client.dto.RemoteMemberAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentMembersDto;
import com.forgeai.project.infrastructure.persistence.entity.WorkspaceJpaEntity;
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
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TaskAssignmentSecurityAndPolicyIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private UserDirectoryRepository userDirectoryRepository;

    @Autowired
    private SpringDataWorkspaceRepository workspaceRepository;

    @MockBean
    private IdentityServiceClient identityServiceClient;

    private UUID orgId;
    private UUID otherOrgId;
    private UUID teamAId;
    private UUID teamBId;

    private UUID pmId;
    private UUID devId;
    private UUID qaId;
    private UUID viewerId;
    private UUID teamLeadAId;
    private UUID outsiderActiveUserId;

    @BeforeEach
    void setUp() {
        orgId = UUID.randomUUID();
        otherOrgId = UUID.randomUUID();
        teamAId = UUID.randomUUID();
        teamBId = UUID.randomUUID();

        pmId = UUID.randomUUID();
        devId = UUID.randomUUID();
        qaId = UUID.randomUUID();
        viewerId = UUID.randomUUID();
        teamLeadAId = UUID.randomUUID();
        outsiderActiveUserId = UUID.randomUUID();

        // Seed active user in user_directory for outsider (proving global active user != org member)
        userDirectoryRepository.save(UserDirectory.builder()
                .id(outsiderActiveUserId)
                .email("outsider@other-org.test")
                .firstName("Owen")
                .lastName("Outsider")
                .status("ACTIVE")
                .updatedAt(Instant.now())
                .build());
    }

    @Test
    @DisplayName("Enforces create/assign/reassign/unassign permissions, persists assigneeName, and preserves assignee on rejection or 503 outage")
    void enforcesOrgTaskAssignmentAndPreservesExistingOnFailure() throws Exception {
        Project orgProject = createOrgProject(orgId, pmId, "AUTHZ", null);

        RemoteMemberAssignmentContextDto pmActor = member(pmId, "pat", "pat@org.test", "Pat", "Manager", "Pat Manager",
                true, "PROJECT_MANAGER", null, false, true, true, true);
        RemoteMemberAssignmentContextDto devAssignee = member(devId, "dana", "dana@org.test", "Dana", "Dev", "Dana Dev",
                true, "DEVELOPER", null, false, false, true, true);
        RemoteMemberAssignmentContextDto qaAssignee = member(qaId, "taylor", "taylor@org.test", "Taylor", "QA", "Taylor QA",
                true, "TESTER", null, false, false, true, true);
        RemoteMemberAssignmentContextDto viewerAssignee = member(viewerId, "vic", "vic@org.test", "Vic", "Viewer", "Vic Viewer",
                true, "VIEWER", null, false, false, false, false);
        RemoteMemberAssignmentContextDto outsider = member(outsiderActiveUserId, "owen", "outsider@other-org.test", "Owen", "Outsider", "Owen Outsider",
                false, null, null, false, false, false, false);

        when(identityServiceClient.getOrganizationAssignmentContext(orgId, pmId, devId, null))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, null, true, pmActor, devAssignee));
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, pmId, qaId, null))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, null, true, pmActor, qaAssignee));
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, pmId, viewerId, null))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, null, true, pmActor, viewerAssignee));
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, pmId, outsiderActiveUserId, null))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, null, true, pmActor, outsider));
        when(identityServiceClient.getOrganizationAssignmentContext(eq(orgId), eq(pmId), isNull(), isNull()))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, null, true, pmActor, null));

        // 1. Authorized PM creates task assigned to active DEVELOPER -> 201 with assigneeName
        CreateTaskCommand createCmd = new CreateTaskCommand(null, "AUTHZ-1", "Enforce policy", "Desc", TaskPriority.HIGH, devId);
        String createdJson = mockMvc.perform(post("/api/v1/projects/" + orgProject.getId() + "/tasks")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createCmd)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assigneeId").value(devId.toString()))
                .andExpect(jsonPath("$.assigneeName").value("Dana Dev"))
                .andReturn().getResponse().getContentAsString();

        UUID taskId = UUID.fromString(objectMapper.readTree(createdJson).get("id").asText());

        // Reload via listTasks still includes persisted assigneeName
        mockMvc.perform(get("/api/v1/projects/" + orgProject.getId() + "/tasks")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].assigneeId").value(devId.toString()))
                .andExpect(jsonPath("$[0].assigneeName").value("Dana Dev"));

        // 2. Developer cannot reassign or unassign tasks (403 Forbidden), preserving Dana Dev
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, devId, qaId, null))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, null, true, devAssignee, qaAssignee));
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/assignee")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", devId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(qaId))))
                .andExpect(status().isForbidden());
        assertThat(taskRepository.findById(taskId).orElseThrow().getAssigneeId()).isEqualTo(devId);

        // 3. Outsider in user_directory who is not in org is rejected with 422, preserving Dana Dev
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/assignee")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(outsiderActiveUserId))))
                .andExpect(status().isUnprocessableEntity());
        assertThat(taskRepository.findById(taskId).orElseThrow().getAssigneeId()).isEqualTo(devId);

        // 4. VIEWER cannot receive tasks (422), preserving Dana Dev
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/assignee")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(viewerId))))
                .andExpect(status().isUnprocessableEntity());
        assertThat(taskRepository.findById(taskId).orElseThrow().getAssigneeId()).isEqualTo(devId);

        // 5. Identity verification failure fails closed with 503 and preserves Dana Dev
        doThrow(new MembershipVerificationException("Identity service unavailable"))
                .when(identityServiceClient).getOrganizationAssignmentContext(orgId, pmId, qaId, null);
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/assignee")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(qaId))))
                .andExpect(status().isServiceUnavailable());
        assertThat(taskRepository.findById(taskId).orElseThrow().getAssigneeId()).isEqualTo(devId);

        // 6. PM reassigns to TESTER when live verification succeeds, then unassigns (null)
        doReturn(new RemoteOrganizationAssignmentContextDto(orgId, null, true, pmActor, qaAssignee))
                .when(identityServiceClient).getOrganizationAssignmentContext(orgId, pmId, qaId, null);
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/assignee")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(qaId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assigneeId").value(qaId.toString()))
                .andExpect(jsonPath("$.assigneeName").value("Taylor QA"));

        // Stale role recheck: PM loses TASK_ASSIGN before unassign -> 403 and Taylor QA stays assigned
        RemoteMemberAssignmentContextDto revokedPm = member(pmId, "pat", "pat@org.test", "Pat", "Manager", "Pat Manager",
                true, "DEVELOPER", null, false, false, true, true);
        doReturn(new RemoteOrganizationAssignmentContextDto(orgId, null, true, revokedPm, null))
                .when(identityServiceClient).getOrganizationAssignmentContext(eq(orgId), eq(pmId), isNull(), isNull());
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/assignee")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(null))))
                .andExpect(status().isForbidden());
        assertThat(taskRepository.findById(taskId).orElseThrow().getAssigneeId()).isEqualTo(qaId);

        // Restored PM unassigns -> 200 with null assigneeId and null assigneeName
        doReturn(new RemoteOrganizationAssignmentContextDto(orgId, null, true, pmActor, null))
                .when(identityServiceClient).getOrganizationAssignmentContext(eq(orgId), eq(pmId), isNull(), isNull());
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/assignee")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assigneeId").doesNotExist())
                .andExpect(jsonPath("$.assigneeName").doesNotExist());
    }

    @Test
    @DisplayName("TEAM_LEAD authority is strictly scoped to matching project teamId; cross-org roles grant no authority")
    void enforcesTeamLeadScopeAndAssignableMembersEndpoint() throws Exception {
        RemoteMemberAssignmentContextDto leadInA = member(teamLeadAId, "lee", "lee@org.test", "Lee", "Lead", "Lee Lead",
                true, "DEVELOPER", "TEAM_LEAD", true, true, true, true, false);
        RemoteMemberAssignmentContextDto leadOutsideTeam = member(teamLeadAId, "lee", "lee@org.test", "Lee", "Lead", "Lee Lead",
                true, "DEVELOPER", null, false, false, true, true, false);
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, teamLeadAId, null, teamAId))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, teamAId, true, leadInA, null));
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, teamLeadAId, null, teamBId))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, teamBId, true, leadOutsideTeam, null));

        Project projectTeamA = createOrgProject(orgId, teamLeadAId, "TEAMA", teamAId);
        Project projectTeamB = createOrgProject(orgId, teamLeadAId, "TEAMB", teamBId);
        Project projectNoTeam = createOrgProject(orgId, teamLeadAId, "NOTM", null);

        RemoteMemberAssignmentContextDto devAssignee = member(devId, "dana", "dana@org.test", "Dana", "Dev", "Dana Dev",
                true, "DEVELOPER", "TEAM_MEMBER", true, false, true, true, false);
        UUID outsideTeamDevId = UUID.randomUUID();
        RemoteMemberAssignmentContextDto outsideTeamDev = member(outsideTeamDevId, "owen2", "owen2@org.test", "Owen", "OtherTeam", "Owen OtherTeam",
                true, "DEVELOPER", null, false, false, true, true, false);
        RemoteMemberAssignmentContextDto pmActor = member(pmId, "pat", "pat@org.test", "Pat", "Manager", "Pat Manager",
                true, "PROJECT_MANAGER", null, false, true, true, true, true);

        when(identityServiceClient.getOrganizationAssignmentContext(orgId, teamLeadAId, devId, teamAId))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, teamAId, true, leadInA, devAssignee));
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, teamLeadAId, outsideTeamDevId, teamAId))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, teamAId, true, leadInA, outsideTeamDev));
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, pmId, outsideTeamDevId, teamAId))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, teamAId, true, pmActor, outsideTeamDev));
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, teamLeadAId, devId, teamBId))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, teamBId, true, leadOutsideTeam, devAssignee));
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, teamLeadAId, devId, null))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, null, true, leadOutsideTeam, devAssignee));
        when(identityServiceClient.getOrganizationAssignmentMembers(orgId, teamLeadAId, teamAId))
                .thenReturn(new RemoteOrganizationAssignmentMembersDto(orgId, teamAId, true, true, true, List.of(devAssignee)));

        // Team A project: TEAM_LEAD can assign to Team A member
        CreateTaskCommand cmd = new CreateTaskCommand(null, "TEAM-1", "Team scoped task", null, TaskPriority.MEDIUM, devId);
        String createdTeamTaskJson = mockMvc.perform(post("/api/v1/projects/" + projectTeamA.getId() + "/tasks")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", teamLeadAId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(cmd)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assigneeName").value("Dana Dev"))
                .andReturn().getResponse().getContentAsString();
        UUID teamTaskId = UUID.fromString(objectMapper.readTree(createdTeamTaskJson).get("id").asText());

        // TEAM_LEAD cannot assign to org DEVELOPER outside Team A (422) -> preserves Dana Dev
        mockMvc.perform(patch("/api/v1/tasks/" + teamTaskId + "/assignee")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", teamLeadAId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(outsideTeamDevId))))
                .andExpect(status().isUnprocessableEntity());
        assertThat(taskRepository.findById(teamTaskId).orElseThrow().getAssigneeId()).isEqualTo(devId);

        // PROJECT_MANAGER (orgAssignAuthority = true) can still assign within project scope
        mockMvc.perform(patch("/api/v1/tasks/" + teamTaskId + "/assignee")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(outsideTeamDevId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assigneeId").value(outsideTeamDevId.toString()));

        // Creating a project with an invalid/foreign teamId fails validation
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, pmId, null, teamBId))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, teamBId, false, pmActor, null));
        mockMvc.perform(post("/api/v1/projects")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateProjectCommand("Invalid Team", "INVTM", "Desc", null, teamBId))))
                .andExpect(status().isBadRequest());

        // Assignable members endpoint returns eligible members and permission flags
        mockMvc.perform(get("/api/v1/projects/" + projectTeamA.getId() + "/assignable-members")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", teamLeadAId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canAssign").value(true))
                .andExpect(jsonPath("$.members[0].displayName").value("Dana Dev"))
                .andExpect(jsonPath("$.members[0].role").value("DEVELOPER"));

        // Team B project and unteamed project: TEAM_LEAD of Team A is denied (403)
        mockMvc.perform(post("/api/v1/projects/" + projectTeamB.getId() + "/tasks")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", teamLeadAId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTaskCommand(null, "TEAM-2", "Blocked team B", null, TaskPriority.MEDIUM, devId))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/projects/" + projectNoTeam.getId() + "/tasks")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", teamLeadAId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTaskCommand(null, "TEAM-3", "Blocked no team", null, TaskPriority.MEDIUM, devId))))
                .andExpect(status().isForbidden());

        // Cross-org access attempt is blocked cleanly
        mockMvc.perform(post("/api/v1/projects/" + projectTeamA.getId() + "/tasks")
                        .header("X-Org-Id", otherOrgId.toString())
                        .header("X-User-Id", teamLeadAId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTaskCommand(null, "TEAM-4", "Cross org", null, TaskPriority.MEDIUM, devId))))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Personal workspace preserves owner-only assignment and Unassigned without requiring org membership")
    void enforcesPersonalWorkspaceOwnershipSemantics() throws Exception {
        UUID personalOwnerId = UUID.randomUUID();
        UUID strangerId = UUID.randomUUID();
        UUID personalWsId = UUID.randomUUID();

        workspaceRepository.saveAndFlush(WorkspaceJpaEntity.builder()
                .id(personalWsId)
                .type("PERSONAL")
                .ownerUserId(personalOwnerId)
                .organizationId(null)
                .name("Personal Workspace")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());

        CreateProjectCommand projCmd = new CreateProjectCommand("Solo App", "SOLO", "Personal", personalWsId, null);
        String projJson = mockMvc.perform(post("/api/v1/projects")
                        .header("X-User-Id", personalOwnerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(projCmd)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Project personalProject = objectMapper.readValue(projJson, Project.class);

        RemoteMemberAssignmentContextDto ownerProfile = member(personalOwnerId, "solo", "solo@forge.ai", "Solo", "Owner", "Solo Owner",
                false, "OWNER", null, false, true, true, true);
        when(identityServiceClient.getUserAssignmentProfile(personalOwnerId)).thenReturn(ownerProfile);

        // Assign to self succeeds
        String taskJson = mockMvc.perform(post("/api/v1/projects/" + personalProject.getId() + "/tasks")
                        .header("X-User-Id", personalOwnerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTaskCommand(null, "SOLO-1", "Self task", null, TaskPriority.MEDIUM, personalOwnerId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assigneeId").value(personalOwnerId.toString()))
                .andExpect(jsonPath("$.assigneeName").value("Solo Owner"))
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(objectMapper.readTree(taskJson).get("id").asText());

        // Assign to stranger fails with 422
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/assignee")
                        .header("X-User-Id", personalOwnerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(strangerId))))
                .andExpect(status().isUnprocessableEntity());

        // Unassign succeeds
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/assignee")
                        .header("X-User-Id", personalOwnerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assigneeId").doesNotExist());

        // Non-owner cannot assign -> 403
        mockMvc.perform(patch("/api/v1/tasks/" + taskId + "/assignee")
                        .header("X-User-Id", strangerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTaskCommand(personalOwnerId))))
                .andExpect(status().isForbidden());

        // Personal project with teamId is rejected -> 400
        CreateProjectCommand personalTeamCmd = new CreateProjectCommand("Solo Team", "SOLOT", "Invalid team", personalWsId, teamAId);
        mockMvc.perform(post("/api/v1/projects")
                        .header("X-User-Id", personalOwnerId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(personalTeamCmd)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Org project persists optional teamId and returns saved teamId across get and list reloads")
    void orgProjectPersistsOptionalTeamIdAcrossReloads() throws Exception {
        RemoteMemberAssignmentContextDto pmActor = member(pmId, "pat", "pat@org.test", "Pat", "Manager", "Pat Manager",
                true, "PROJECT_MANAGER", null, false, true, true, true, true);
        when(identityServiceClient.getOrganizationAssignmentContext(orgId, pmId, null, teamAId))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, teamAId, true, pmActor, null));

        Project withTeam = createOrgProject(orgId, pmId, "WITHTEAM", teamAId);
        Project withoutTeam = createOrgProject(orgId, pmId, "NOTEAM", null);

        mockMvc.perform(get("/api/v1/projects/" + withTeam.getId())
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.teamId").value(teamAId.toString()));

        mockMvc.perform(get("/api/v1/projects/" + withoutTeam.getId())
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.teamId").doesNotExist());

        mockMvc.perform(get("/api/v1/projects")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", pmId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.key=='WITHTEAM')].teamId").value(teamAId.toString()));
    }

    private Project createOrgProject(UUID organizationId, UUID actorId, String key, UUID teamId) throws Exception {
        CreateProjectCommand cmd = new CreateProjectCommand("Project " + key, key, "Description", null, teamId);
        String res = mockMvc.perform(post("/api/v1/projects")
                        .header("X-Org-Id", organizationId.toString())
                        .header("X-User-Id", actorId.toString())
                        .header("X-Permissions", "PROJECT_CREATE,PROJECT_READ")
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(cmd)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readValue(res, Project.class);
    }

    private RemoteMemberAssignmentContextDto member(
            UUID userId, String username, String email, String firstName, String lastName, String displayName,
            boolean activeOrgMember, String roleName, String teamRoleName, boolean teamMember,
            boolean canAssign, boolean canCreate, boolean canReceive) {
        return member(userId, username, email, firstName, lastName, displayName, activeOrgMember,
                roleName, teamRoleName, teamMember, canAssign, canCreate, canReceive, null);
    }

    private RemoteMemberAssignmentContextDto member(
            UUID userId, String username, String email, String firstName, String lastName, String displayName,
            boolean activeOrgMember, String roleName, String teamRoleName, boolean teamMember,
            boolean canAssign, boolean canCreate, boolean canReceive, Boolean orgAssignAuthority) {
        return new RemoteMemberAssignmentContextDto(
                userId, username, email, firstName, lastName, displayName,
                "ACTIVE", activeOrgMember, activeOrgMember ? "ACTIVE" : null,
                roleName, teamRoleName, teamMember,
                canAssign ? Set.of("PROJECT_READ", "PROJECT_UPDATE", "TASK_ASSIGN")
                        : canCreate ? Set.of("PROJECT_READ", "PROJECT_UPDATE")
                        : Set.of("PROJECT_READ"),
                canAssign, canCreate, canReceive, orgAssignAuthority
        );
    }
}
