package com.forgeai.project.application.service;

import com.forgeai.project.application.command.CreateTaskCommand;
import com.forgeai.project.application.command.LinkCodeArtifactCommand;
import com.forgeai.project.application.command.AssignTaskCommand;
import com.forgeai.project.application.command.UpdateTaskStatusCommand;
import com.forgeai.project.domain.event.CodeLinkedEvent;
import com.forgeai.project.domain.event.TaskCreatedEvent;
import com.forgeai.project.domain.event.TaskStatusChangedEvent;
import com.forgeai.project.domain.exception.*;
import com.forgeai.project.domain.model.*;
import com.forgeai.project.domain.repository.*;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.client.dto.RemoteMemberAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentMembersDto;
import com.forgeai.project.infrastructure.outbox.OutboxService;
import com.forgeai.project.infrastructure.persistence.entity.WorkspaceJpaEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import com.forgeai.project.presentation.dto.AssignableMemberDto;
import com.forgeai.project.presentation.dto.AssignableMembersResponse;
import com.forgeai.project.presentation.dto.TaskResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskApplicationService {

    private final ProjectRepository projectRepository;
    private final RequirementRepository requirementRepository;
    private final TaskRepository taskRepository;
    private final CodeLinkRepository codeLinkRepository;
    private final UserDirectoryRepository userDirectoryRepository;
    private final OutboxService outboxService;
    private final SpringDataWorkspaceRepository workspaceRepository;

    @Autowired(required = false)
    private IdentityServiceClient identityServiceClient;

    @Autowired(required = false)
    private ProjectRepositoryLinkRepository projectRepositoryLinkRepository;

    @Autowired(required = false)
    private com.forgeai.project.infrastructure.client.SourceControlClient sourceControlClient;

    public void setIdentityServiceClient(IdentityServiceClient identityServiceClient) {
        this.identityServiceClient = identityServiceClient;
    }

    @Transactional
    public Task createTask(UUID organizationId, UUID projectId, UUID reporterId, CreateTaskCommand command) {
        if (reporterId == null) {
            throw new IllegalArgumentException("Reporter ID must be provided via tenant context");
        }

        // 1. Validate project
        Project project = resolveProject(organizationId, projectId, reporterId);
        UUID effectiveOrgId = project.getOrganizationId();

        // 2. Validate requirement if supplied and ensure it belongs to the SAME project
        // and workspace
        if (command.requirementId() != null) {
            Requirement req;
            if (effectiveOrgId != null) {
                req = requirementRepository.findByIdAndOrganizationId(command.requirementId(), effectiveOrgId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "Requirement not found: id=" + command.requirementId() + " in org=" + effectiveOrgId));
            } else {
                req = requirementRepository.findById(command.requirementId())
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "Requirement not found: id=" + command.requirementId()));
            }
            if (project.getWorkspaceId() != null && req.getWorkspaceId() != null
                    && !project.getWorkspaceId().equals(req.getWorkspaceId())) {
                throw new IllegalArgumentException(
                        "Requirement " + command.requirementId() + " does not belong to the active project workspace.");
            }
            if (!req.getProjectId().equals(projectId)) {
                throw new IllegalArgumentException("Requirement " + command.requirementId() + " belongs to project "
                        + req.getProjectId() + ", not " + projectId);
            }
        }

        // 3. Unique task key within project (case-insensitive normalization matches
        // persisted uppercase key)
        String normalizedTaskKey = command.taskKey().trim().toUpperCase();
        if (taskRepository.existsByProjectIdAndTaskKey(projectId, normalizedTaskKey)) {
            throw new DuplicateResourceException(
                    "Task with key '" + normalizedTaskKey + "' already exists in project " + projectId);
        }

        // 4. Enforce actor permissions and assignee membership/eligibility against
        // persisted project scope
        enforceTaskOperationPolicy(project, reporterId, command.assigneeId(), command.assigneeId() != null);

        Instant now = Instant.now();
        TaskPriority priority = command.priority() != null ? command.priority() : TaskPriority.MEDIUM;
        Task task = Task.builder()
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(effectiveOrgId)
                .requirementId(command.requirementId())
                .taskKey(command.taskKey().toUpperCase())
                .title(command.title())
                .description(command.description())
                .status(TaskStatus.TODO)
                .priority(priority)
                .assigneeId(command.assigneeId())
                .reporterId(reporterId)
                .version(1)
                .createdAt(now)
                .updatedAt(now)
                .build();

        Task saved = taskRepository.save(task);

        // Outbox event
        TaskCreatedEvent event = TaskCreatedEvent.builder()
                .taskId(saved.getId())
                .projectId(saved.getProjectId())
                .workspaceId(saved.getWorkspaceId())
                .organizationId(effectiveOrgId != null ? effectiveOrgId
                        : UUID.fromString("00000000-0000-0000-0000-000000000000"))
                .taskKey(saved.getTaskKey())
                .title(saved.getTitle())
                .status(saved.getStatus())
                .priority(saved.getPriority())
                .assigneeId(saved.getAssigneeId())
                .reporterId(saved.getReporterId())
                .timestamp(now)
                .build();
        outboxService.publish(event, "trace-task-" + saved.getId());

        log.info("Created task: id={}, key={}, projectId={}", saved.getId(), saved.getTaskKey(), projectId);
        return saved;
    }

    @Transactional
    public Task updateTaskStatus(UUID organizationId, UUID taskId, UpdateTaskStatusCommand command) {
        return updateTaskStatus(organizationId, taskId, null, command);
    }

    @Transactional
    public Task updateTaskStatus(UUID organizationId, UUID taskId, UUID userId, UpdateTaskStatusCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to update task status");
        }
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = resolveProject(organizationId, task.getProjectId(), userId);
        verifyProjectWriteAccess(project, userId);

        if (command.version() != null && !command.version().equals(task.getVersion())) {
            throw new jakarta.persistence.OptimisticLockException(
                    "Task " + taskId + " has version " + task.getVersion() + ", but command had " + command.version());
        }

        TaskStatus currentStatus = task.getStatus();
        TaskStatus targetStatus = command.status();

        if (!currentStatus.canTransitionTo(targetStatus)) {
            throw new InvalidTaskStatusTransitionException(
                    "Invalid state transition from " + currentStatus + " to " + targetStatus);
        }

        task.setStatus(targetStatus);
        task.setUpdatedAt(Instant.now());

        Task updated = taskRepository.save(task);

        // Outbox event
        TaskStatusChangedEvent event = TaskStatusChangedEvent.builder()
                .taskId(updated.getId())
                .projectId(updated.getProjectId())
                .workspaceId(updated.getWorkspaceId())
                .organizationId(updated.getOrganizationId() != null ? updated.getOrganizationId()
                        : UUID.fromString("00000000-0000-0000-0000-000000000000"))
                .taskKey(updated.getTaskKey())
                .oldStatus(currentStatus)
                .newStatus(targetStatus)
                .timestamp(Instant.now())
                .build();
        outboxService.publish(event, "trace-task-status-" + updated.getId());

        log.info("Updated task status: id={}, from={}, to={}", taskId, currentStatus, targetStatus);
        return updated;
    }

    @Transactional
    public CodeLink linkCodeArtifact(UUID organizationId, UUID taskId, LinkCodeArtifactCommand command) {
        return linkCodeArtifact(organizationId, taskId, null, command);
    }

    @Transactional
    public CodeLink linkCodeArtifact(UUID organizationId, UUID taskId, UUID userId, LinkCodeArtifactCommand command) {
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = resolveProject(organizationId, task.getProjectId(), userId);
        verifyProjectWriteAccess(project, userId);

        if (command.repositoryId() == null) {
            throw new IllegalArgumentException("repositoryId is required when linking code artifacts.");
        }
        UUID effectiveOrgId = project.getOrganizationId();
        if (projectRepositoryLinkRepository != null) {
            boolean linkedToProject = effectiveOrgId != null
                    ? projectRepositoryLinkRepository.existsByProjectIdAndRepositoryId(effectiveOrgId, project.getId(),
                            command.repositoryId())
                    : projectRepositoryLinkRepository.existsByProjectIdAndRepositoryId(project.getId(),
                            command.repositoryId());
            if (!linkedToProject) {
                throw new AccessDeniedException(
                        "Selected repository is not linked to this project. Link the repository to the project first.");
            }
        }
        if (sourceControlClient != null) {
            var repoOpt = effectiveOrgId != null
                    ? sourceControlClient.getRepository(effectiveOrgId, command.repositoryId())
                    : sourceControlClient.getRepository(project.getWorkspaceId(), null, command.repositoryId());
            if (repoOpt.isEmpty()) {
                throw new AccessDeniedException(
                        "Selected repository is unavailable or does not belong to the active workspace.");
            }
        }

        if (codeLinkRepository.existsByTaskIdAndLinkTypeAndExternalRefAndRepositoryId(
                taskId, command.linkType(), command.externalRef(), command.repositoryId())) {
            throw new DuplicateResourceException("Code link for task " + taskId + " with ref " + command.externalRef()
                    + " and repository " + command.repositoryId() + " already exists");
        }

        Instant now = Instant.now();
        CodeLink codeLink = CodeLink.builder()
                .workspaceId(task.getWorkspaceId())
                .organizationId(effectiveOrgId)
                .taskId(task.getId())
                .linkType(command.linkType())
                .externalRef(command.externalRef())
                .repositoryId(command.repositoryId())
                .createdBy(command.createdBy() != null ? command.createdBy() : "USER")
                .createdAt(now)
                .build();

        CodeLink saved = codeLinkRepository.save(codeLink);

        // Outbox event
        CodeLinkedEvent event = CodeLinkedEvent.builder()
                .codeLinkId(saved.getId())
                .workspaceId(saved.getWorkspaceId())
                .organizationId(effectiveOrgId != null ? effectiveOrgId
                        : UUID.fromString("00000000-0000-0000-0000-000000000000"))
                .taskId(task.getId())
                .linkType(saved.getLinkType())
                .externalRef(saved.getExternalRef())
                .repositoryId(saved.getRepositoryId())
                .timestamp(now)
                .build();
        outboxService.publish(event, "trace-codelink-" + saved.getId());

        log.info("Linked code artifact to task: taskId={}, linkType={}, ref={}", taskId, saved.getLinkType(),
                saved.getExternalRef());
        return saved;
    }

    @Transactional(readOnly = true)
    public Task getTaskById(UUID organizationId, UUID taskId) {
        return getTaskById(organizationId, taskId, null);
    }

    @Transactional(readOnly = true)
    public Task getTaskById(UUID organizationId, UUID taskId, UUID userId) {
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        resolveProject(organizationId, task.getProjectId(), userId);
        return task;
    }

    @Transactional(readOnly = true)
    public List<Task> listTasks(UUID organizationId, UUID projectId, TaskStatus status) {
        return listTasks(organizationId, projectId, null, status);
    }

    @Transactional(readOnly = true)
    public List<Task> listTasks(UUID organizationId, UUID projectId, UUID userId, TaskStatus status) {
        Project project = resolveProject(organizationId, projectId, userId);
        UUID effectiveOrgId = project.getOrganizationId();
        if (effectiveOrgId != null) {
            if (status != null) {
                return taskRepository.findAllByOrganizationIdAndProjectIdAndStatus(effectiveOrgId, projectId, status);
            }
            return taskRepository.findAllByOrganizationIdAndProjectId(effectiveOrgId, projectId);
        }

        if (status != null) {
            return taskRepository.findAllByProjectIdAndStatus(projectId, status);
        }
        return taskRepository.findAllByProjectId(projectId);
    }

    @Transactional(readOnly = true)
    public List<CodeLink> getCodeLinksForTask(UUID organizationId, UUID taskId) {
        return getCodeLinksForTask(organizationId, taskId, null);
    }

    @Transactional(readOnly = true)
    public List<CodeLink> getCodeLinksForTask(UUID organizationId, UUID taskId, UUID userId) {
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        resolveProject(organizationId, task.getProjectId(), userId);
        UUID effectiveOrgId = task.getOrganizationId();
        if (effectiveOrgId != null) {
            return codeLinkRepository.findAllByOrganizationIdAndTaskId(effectiveOrgId, taskId);
        }

        return codeLinkRepository.findAllByTaskId(taskId);
    }

    public Project resolveProject(UUID organizationId, UUID projectId, UUID userId) {
        if (projectId == null) {
            throw new IllegalArgumentException("Project ID is required");
        }
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Project not found: id=" + projectId));

        if (project.getOrganizationId() != null) {
            if (organizationId != null && !organizationId.equals(project.getOrganizationId())) {
                throw new ResourceNotFoundException("Project not found: id=" + projectId + " in org=" + organizationId);
            }
            if (organizationId == null) {
                throw new AccessDeniedException("Access denied: Project belongs to an organization");
            }
        } else {
            if (organizationId != null) {
                throw new ResourceNotFoundException("Project not found: id=" + projectId + " in org=" + organizationId);
            }
            verifyPersonalProjectOwnership(project,
                    userId != null ? userId : com.forgeai.project.infrastructure.security.TenantContext.getUserId());
        }
        return project;
    }

    private void verifyPersonalProjectOwnership(Project project, UUID userId) {
        if (project.getOrganizationId() == null) {
            WorkspaceJpaEntity ws = workspaceRepository.findById(project.getWorkspaceId())
                    .orElseThrow(
                            () -> new ResourceNotFoundException("Workspace not found: id=" + project.getWorkspaceId()));
            if (userId == null || !userId.equals(ws.getOwnerUserId())) {
                throw new AccessDeniedException("Access denied to personal project: " + project.getId());
            }
        }
    }

    @Transactional
    public Task assignTask(UUID organizationId, UUID taskId, UUID actorUserId, AssignTaskCommand command) {
        if (actorUserId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to assign tasks");
        }
        Task existing = getTaskById(organizationId, taskId, actorUserId);
        Project project = resolveProject(organizationId, existing.getProjectId(), actorUserId);

        if (command != null && command.version() != null && existing.getVersion() != null
                && !command.version().equals(existing.getVersion())) {
            throw new ObjectOptimisticLockingFailureException(Task.class, taskId);
        }

        UUID targetAssigneeId = command != null ? command.assigneeId() : null;
        enforceTaskOperationPolicy(project, actorUserId, targetAssigneeId, true);

        existing.setAssigneeId(targetAssigneeId);
        existing.setUpdatedAt(Instant.now());
        return taskRepository.save(existing);
    }

    @Transactional
    public AssignableMembersResponse listAssignableMembers(UUID organizationId, UUID projectId, UUID actorUserId) {
        if (actorUserId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required");
        }
        Project project = resolveProject(organizationId, projectId, actorUserId);

        if (project.getOrganizationId() == null) {
            WorkspaceJpaEntity ws = workspaceRepository.findById(project.getWorkspaceId())
                    .orElseThrow(
                            () -> new ResourceNotFoundException("Workspace not found: id=" + project.getWorkspaceId()));
            if (!actorUserId.equals(ws.getOwnerUserId())) {
                throw new AccessDeniedException("Access denied to personal project: " + project.getId());
            }

            List<AssignableMemberDto> ownerList = List.of();
            if (identityServiceClient != null) {
                RemoteMemberAssignmentContextDto profile = identityServiceClient
                        .getUserAssignmentProfile(ws.getOwnerUserId());
                if (profile != null && "ACTIVE".equalsIgnoreCase(profile.userStatus())) {
                    syncUserDirectoryFromContext(profile);
                    ownerList = List.of(new AssignableMemberDto(
                            profile.userId(),
                            profile.displayName(),
                            profile.username(),
                            profile.email(),
                            "OWNER",
                            null));
                }
            } else {
                Optional<UserDirectory> localOwner = userDirectoryRepository.findById(ws.getOwnerUserId())
                        .filter(UserDirectory::isActive);
                if (localOwner.isPresent()) {
                    UserDirectory u = localOwner.get();
                    ownerList = List.of(new AssignableMemberDto(
                            u.getId(),
                            formatUserDirectoryDisplayName(u),
                            null,
                            u.getEmail(),
                            "OWNER",
                            null));
                }
            }
            return new AssignableMembersResponse(
                    project.getId(), project.getWorkspaceId(), null, null, true, true, ownerList);
        }

        if (identityServiceClient == null) {
            throw new MembershipVerificationException("Identity verification service is unavailable right now.");
        }
        RemoteOrganizationAssignmentMembersDto remote = identityServiceClient.getOrganizationAssignmentMembers(
                project.getOrganizationId(), actorUserId, project.getTeamId());

        List<AssignableMemberDto> members = remote.members() == null ? List.of()
                : remote.members().stream()
                        .peek(this::syncUserDirectoryFromContext)
                        .map(m -> new AssignableMemberDto(
                                m.userId(),
                                m.displayName(),
                                m.username(),
                                m.email(),
                                m.roleName(),
                                m.teamRoleName()))
                        .toList();

        return new AssignableMembersResponse(
                project.getId(),
                project.getWorkspaceId(),
                project.getOrganizationId(),
                project.getTeamId(),
                remote.canAssign(),
                remote.canCreateTasks(),
                members);
    }

    @Transactional
    public TaskResponse toTaskResponse(Task task) {
        return toTaskResponse(task, null, null, null);
    }

    @Transactional
    public TaskResponse toTaskResponse(Task task, String requirementKey, Integer linkedPrNumber, String branchName) {
        if (task == null) {
            return null;
        }
        String assigneeName = resolveAssigneeDisplayName(task.getAssigneeId());
        return TaskResponse.from(task, requirementKey, linkedPrNumber, branchName, assigneeName, null);
    }

    public TaskResponse toTaskResponse(
            Task task,
            String requirementKey,
            Integer linkedPrNumber,
            String branchName,
            String preResolvedAssigneeName) {
        if (task == null) {
            return null;
        }
        String assigneeName = preResolvedAssigneeName;
        if (assigneeName == null && task.getAssigneeId() != null) {
            assigneeName = resolveAssigneeDisplayName(task.getAssigneeId());
        }
        return TaskResponse.from(task, requirementKey, linkedPrNumber, branchName, assigneeName, null);
    }

    @Transactional(readOnly = true)
    public Map<UUID, String> resolveAssigneeDisplayNames(Collection<UUID> assigneeIds) {
        if (assigneeIds == null || assigneeIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<UUID> distinctIds = assigneeIds.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (distinctIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<UUID, String> names = new HashMap<>();
        List<UserDirectory> found = userDirectoryRepository.findAllById(distinctIds);
        if (found != null) {
            for (UserDirectory u : found) {
                String formatted = formatUserDirectoryDisplayName(u);
                if (formatted != null && !formatted.isBlank()) {
                    names.put(u.getId(), formatted);
                }
            }
        }
        return names;
    }

    @Transactional(readOnly = true)
    public void authorizeTaskCreation(UUID organizationId, UUID projectId, UUID actorUserId) {
        authorizeTaskCreation(organizationId, projectId, actorUserId, null);
    }

    @Transactional(readOnly = true)
    public void authorizeTaskCreation(UUID organizationId, UUID projectId, UUID actorUserId, UUID targetAssigneeId) {
        if (actorUserId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to create tasks");
        }
        Project project = resolveProject(organizationId, projectId, actorUserId);
        enforceTaskOperationPolicy(project, actorUserId, targetAssigneeId, targetAssigneeId != null);
    }

    public void verifyProjectWriteAccess(Project project, UUID actorUserId) {
        verifyProjectWriteAccess(project, actorUserId, workspaceRepository, identityServiceClient);
    }

    public static void verifyProjectWriteAccess(
            Project project,
            UUID actorUserId,
            SpringDataWorkspaceRepository workspaceRepository,
            IdentityServiceClient identityServiceClient) {
        enforceProjectPermissionPolicy(
                project, actorUserId, null, false, workspaceRepository, identityServiceClient, null);
    }

    private void enforceTaskOperationPolicy(
            Project project,
            UUID actorUserId,
            UUID targetAssigneeId,
            boolean requiresAssignPermission) {
        enforceProjectPermissionPolicy(
                project,
                actorUserId,
                targetAssigneeId,
                requiresAssignPermission,
                workspaceRepository,
                identityServiceClient,
                userDirectoryRepository);
    }

    private static void enforceProjectPermissionPolicy(
            Project project,
            UUID actorUserId,
            UUID targetAssigneeId,
            boolean requiresAssignPermission,
            SpringDataWorkspaceRepository workspaceRepository,
            IdentityServiceClient identityServiceClient,
            UserDirectoryRepository userDirectoryRepository) {
        if (project == null) {
            return;
        }
        if (project.getOrganizationId() == null) {
            WorkspaceJpaEntity ws = workspaceRepository.findById(project.getWorkspaceId())
                    .orElseThrow(
                            () -> new ResourceNotFoundException("Workspace not found: id=" + project.getWorkspaceId()));
            if (actorUserId == null || !actorUserId.equals(ws.getOwnerUserId())) {
                throw new AccessDeniedException("Access denied to personal project: " + project.getId());
            }
            if (targetAssigneeId != null) {
                if (!targetAssigneeId.equals(ws.getOwnerUserId())) {
                    throw new InvalidTaskAssignmentException(
                            "Personal workspace tasks can only be assigned to the workspace owner or left unassigned");
                }
                if (identityServiceClient != null) {
                    RemoteMemberAssignmentContextDto profile = identityServiceClient
                            .getUserAssignmentProfile(targetAssigneeId);
                    if (profile == null || !"ACTIVE".equalsIgnoreCase(profile.userStatus())) {
                        String status = profile != null ? profile.userStatus() : "MISSING";
                        throw new InvalidTaskAssignmentException(
                                "Assignee user is not active (" + status + "): " + targetAssigneeId);
                    }
                    syncUserDirectoryFromContext(profile, userDirectoryRepository);
                } else if (userDirectoryRepository != null) {
                    validateAssignee(targetAssigneeId, userDirectoryRepository);
                }
            }
            return;
        }

        if (actorUserId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required");
        }
        if (identityServiceClient == null) {
            throw new MembershipVerificationException("Identity verification service is unavailable right now.");
        }

        RemoteOrganizationAssignmentContextDto ctx = identityServiceClient.getOrganizationAssignmentContext(
                project.getOrganizationId(),
                actorUserId,
                targetAssigneeId,
                project.getTeamId());
        if (ctx == null) {
            throw new MembershipVerificationException(
                    "Identity verification service returned an empty authorization context.");
        }

        if (!ctx.teamScopeValid()) {
            throw new AccessDeniedException("Project team scope is invalid or does not belong to this organization");
        }
        if (ctx.actor() == null || !ctx.actor().activeOrgMember()) {
            throw new AccessDeniedException("You are not an active member of this project's organization");
        }
        if (ctx.actor().userStatus() != null && !"ACTIVE".equalsIgnoreCase(ctx.actor().userStatus())) {
            throw new AccessDeniedException("Your user account is not active in this organization");
        }
        if (ctx.actor().membershipStatus() != null && !"ACTIVE".equalsIgnoreCase(ctx.actor().membershipStatus())) {
            throw new AccessDeniedException("Your membership in this organization is not active");
        }
        if ("VIEWER".equalsIgnoreCase(ctx.actor().roleName())
                || "VIEWER".equalsIgnoreCase(ctx.actor().teamRoleName())) {
            throw new AccessDeniedException("Viewer role has read-only access and cannot modify project items");
        }
        if (requiresAssignPermission) {
            if (!ctx.actor().canAssignTasks()) {
                throw new AccessDeniedException(
                        "You do not have permission to assign, reassign, or unassign tasks in this project");
            }
        } else if (!ctx.actor().canCreateTasks()) {
            throw new AccessDeniedException(
                    "You do not have permission to create or modify work items in this project");
        }

        if (targetAssigneeId != null) {
            RemoteMemberAssignmentContextDto assignee = ctx.assignee();
            if (assignee == null || "MISSING".equalsIgnoreCase(assignee.userStatus())) {
                throw new InvalidTaskAssignmentException(
                        "Assignee user does not exist in user directory: " + targetAssigneeId);
            }
            if (!"ACTIVE".equalsIgnoreCase(assignee.userStatus())) {
                throw new InvalidTaskAssignmentException(
                        "Assignee user is not in ACTIVE status: " + targetAssigneeId + " (status: "
                                + assignee.userStatus() + ")");
            }
            if (!assignee.activeOrgMember()) {
                throw new InvalidTaskAssignmentException(
                        "Assignee is not an active member of this project's organization: " + targetAssigneeId);
            }
            if (!assignee.canReceiveTasks()) {
                throw new InvalidTaskAssignmentException(
                        "Assignee role (" + (assignee.roleName() != null ? assignee.roleName() : "UNKNOWN")
                                + ") is not permitted to receive task assignments");
            }
            if (Boolean.FALSE.equals(ctx.actor().orgAssignAuthority()) && !assignee.teamMember()) {
                throw new InvalidTaskAssignmentException(
                        "Team Lead can only assign tasks to active members of the project's team");
            }
            syncUserDirectoryFromContext(assignee, userDirectoryRepository);
        }
    }

    private void syncUserDirectoryFromContext(RemoteMemberAssignmentContextDto profile) {
        syncUserDirectoryFromContext(profile, userDirectoryRepository);
    }

    private static void syncUserDirectoryFromContext(
            RemoteMemberAssignmentContextDto profile,
            UserDirectoryRepository userDirectoryRepository) {
        if (profile == null || profile.userId() == null || userDirectoryRepository == null) {
            return;
        }
        Optional<UserDirectory> existingOpt = userDirectoryRepository.findById(profile.userId());
        String email = (profile.email() != null && !profile.email().isBlank())
                ? profile.email()
                : (existingOpt.map(UserDirectory::getEmail).orElse("unknown@forgeai.local"));
        String firstName = profile.firstName() != null
                ? profile.firstName()
                : (profile.displayName() != null && existingOpt.map(UserDirectory::getFirstName).isEmpty()
                        ? profile.displayName()
                        : existingOpt.map(UserDirectory::getFirstName).orElse(null));
        String lastName = profile.lastName() != null
                ? profile.lastName()
                : existingOpt.map(UserDirectory::getLastName).orElse(null);
        String status = (profile.userStatus() != null && !"MISSING".equalsIgnoreCase(profile.userStatus()))
                ? profile.userStatus()
                : existingOpt.map(UserDirectory::getStatus).orElse("ACTIVE");

        userDirectoryRepository.save(UserDirectory.builder()
                .id(profile.userId())
                .email(email)
                .firstName(firstName)
                .lastName(lastName)
                .status(status)
                .updatedAt(Instant.now())
                .build());
    }

    private String resolveAssigneeDisplayName(UUID assigneeId) {
        if (assigneeId == null) {
            return null;
        }
        Optional<UserDirectory> local = userDirectoryRepository.findById(assigneeId);
        if (local.isPresent()) {
            return formatUserDirectoryDisplayName(local.get());
        }
        if (identityServiceClient != null) {
            try {
                RemoteMemberAssignmentContextDto profile = identityServiceClient.getUserAssignmentProfile(assigneeId);
                if (profile != null && !"MISSING".equalsIgnoreCase(profile.userStatus())) {
                    syncUserDirectoryFromContext(profile);
                    return profile.displayName();
                }
            } catch (RuntimeException ignored) {
                log.debug("Could not hydrate display name for assignee {} from identity-service", assigneeId);
            }
        }
        return null;
    }

    private String formatUserDirectoryDisplayName(UserDirectory u) {
        String fullName = Stream.of(u.getFirstName(), u.getLastName())
                .filter(s -> s != null && !s.isBlank())
                .collect(Collectors.joining(" "));
        if (!fullName.isBlank()) {
            return fullName;
        }
        return (u.getEmail() != null && !u.getEmail().isBlank()) ? u.getEmail() : u.getId().toString();
    }

    private static void validateAssignee(UUID assigneeId, UserDirectoryRepository userDirectoryRepository) {
        UserDirectory user = userDirectoryRepository.findById(assigneeId)
                .orElseThrow(() -> new InvalidTaskAssignmentException(
                        "Assignee user does not exist in user directory: " + assigneeId));

        if (!user.isActive()) {
            throw new InvalidTaskAssignmentException(
                    "Assignee user is not in ACTIVE status: " + assigneeId + " (status: " + user.getStatus() + ")");
        }
    }
}
