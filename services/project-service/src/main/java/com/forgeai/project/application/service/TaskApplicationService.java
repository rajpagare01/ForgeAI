package com.forgeai.project.application.service;

import com.forgeai.project.application.command.BulkUpdateTasksCommand;
import com.forgeai.project.application.command.CreateTaskCommand;
import com.forgeai.project.application.command.LinkCodeArtifactCommand;
import com.forgeai.project.application.command.AssignTaskCommand;
import com.forgeai.project.application.command.ReorderTaskCommand;
import com.forgeai.project.application.command.UpdateTaskCommand;
import com.forgeai.project.application.command.UpdateTaskStatusCommand;
import com.forgeai.project.domain.event.CodeLinkedEvent;
import com.forgeai.project.domain.event.TaskCreatedEvent;
import com.forgeai.project.domain.event.TaskLifecycleEvent;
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
import com.forgeai.project.presentation.dto.ProjectBoardEvent;
import com.forgeai.project.presentation.dto.TaskResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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

    @Autowired(required = false)
    private ProjectLabelRepository projectLabelRepository;

    @Autowired(required = false)
    private SprintRepository sprintRepository;

    @Autowired(required = false)
    private MilestoneRepository milestoneRepository;

    @Autowired(required = false)
    private AuditService auditService;

    @Autowired(required = false)
    private TaskActivityService taskActivityService;

    @Autowired(required = false)
    private ProjectWorkflowApplicationService workflowApplicationService;

    @Autowired(required = false)
    private ProjectEventStreamService eventStreamService;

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

        validateScheduleDates(command.startDate(), command.dueDate());
        validateSprintForProject(project, command.sprintId());
        validateMilestoneForProject(project, command.milestoneId());
        validateParentTaskForProject(project, null, command.parentTaskId());
        List<ProjectLabel> resolvedLabels = resolveLabels(project.getId(), command.labelIds());

        Instant now = Instant.now();
        TaskPriority priority = command.priority() != null ? command.priority() : TaskPriority.MEDIUM;
        TaskType taskType = command.taskType() != null ? command.taskType() : TaskType.TASK;
        String boardRank = (command.boardRank() != null && !command.boardRank().isBlank())
                ? command.boardRank().trim()
                : LexoRankUtil.DEFAULT_RANK;

        Task task = Task.builder()
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(effectiveOrgId)
                .requirementId(command.requirementId())
                .sprintId(command.sprintId())
                .milestoneId(command.milestoneId())
                .parentTaskId(command.parentTaskId())
                .taskKey(command.taskKey().toUpperCase())
                .title(command.title())
                .description(command.description())
                .status(TaskStatus.TODO)
                .priority(priority)
                .taskType(taskType)
                .startDate(command.startDate())
                .dueDate(command.dueDate())
                .storyPoints(command.storyPoints())
                .estimatedHours(command.estimatedHours())
                .loggedHours(BigDecimal.ZERO)
                .boardRank(boardRank)
                .assigneeId(command.assigneeId())
                .reporterId(reporterId)
                .labels(resolvedLabels)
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
        if (taskActivityService != null) {
            taskActivityService.recordEntry(saved, reporterId, "TASK_CREATED", null, null, saved.getTaskKey());
        }
        publishBoardEvent("TASK_CREATED", saved, reporterId, Map.of("title", saved.getTitle()));
        recordAudit(effectiveOrgId, saved.getWorkspaceId(), reporterId, "TASK_CREATED", "TASK",
                saved.getId().toString(), "CREATE", Map.of("taskKey", saved.getTaskKey(), "projectId", projectId.toString()));

        log.info("Created task: id={}, key={}, projectId={}", saved.getId(), saved.getTaskKey(), projectId);
        return saved;
    }

    @Transactional
    public Task updateTaskStatus(UUID organizationId, UUID taskId, UpdateTaskStatusCommand command) {
        return updateTaskStatus(organizationId, taskId, null, command, false);
    }

    @Transactional
    public Task updateTaskStatus(UUID organizationId, UUID taskId, UUID userId, UpdateTaskStatusCommand command) {
        return updateTaskStatus(organizationId, taskId, userId, command, false);
    }

    @Transactional
    public Task updateTaskStatus(
            UUID organizationId,
            UUID taskId,
            UUID userId,
            UpdateTaskStatusCommand command,
            boolean strictWip) {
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

        String wipWarning = workflowApplicationService != null
                ? workflowApplicationService.checkWipLimitOnTransition(project.getId(), currentStatus, targetStatus, strictWip)
                : null;

        Task beforeSnapshot = taskActivityService != null ? TaskActivityService.snapshot(task) : null;
        task.setStatus(targetStatus);
        task.setUpdatedAt(Instant.now());

        Task updated = taskRepository.save(task);
        updated.setWipWarning(wipWarning);
        if (taskActivityService != null) {
            taskActivityService.recordTaskDiffs(beforeSnapshot, updated, userId, "STATUS_CHANGED");
        }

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
        publishBoardEvent("TASK_UPDATED", updated, userId, Map.of("oldStatus", currentStatus.name()));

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
    public TaskPage searchTasks(UUID organizationId, UUID projectId, UUID userId, TaskSearchCriteria rawCriteria) {
        Project project = resolveProject(organizationId, projectId, userId);
        TaskSearchCriteria scoped = TaskSearchCriteria.builder()
                .projectId(project.getId())
                .organizationId(project.getOrganizationId())
                .workspaceId(project.getWorkspaceId())
                .query(rawCriteria != null ? rawCriteria.query() : null)
                .status(rawCriteria != null ? rawCriteria.status() : null)
                .priority(rawCriteria != null ? rawCriteria.priority() : null)
                .taskType(rawCriteria != null ? rawCriteria.taskType() : null)
                .assigneeId(rawCriteria != null ? rawCriteria.assigneeId() : null)
                .labelId(rawCriteria != null ? rawCriteria.labelId() : null)
                .sprintId(rawCriteria != null ? rawCriteria.sprintId() : null)
                .backlogOnly(rawCriteria != null ? rawCriteria.backlogOnly() : null)
                .milestoneId(rawCriteria != null ? rawCriteria.milestoneId() : null)
                .parentTaskId(rawCriteria != null ? rawCriteria.parentTaskId() : null)
                .overdue(rawCriteria != null ? rawCriteria.overdue() : null)
                .sortBy(rawCriteria != null ? rawCriteria.sortBy() : null)
                .sortDir(rawCriteria != null ? rawCriteria.sortDir() : null)
                .page(rawCriteria != null ? rawCriteria.page() : null)
                .size(rawCriteria != null ? rawCriteria.size() : null)
                .build();
        return taskRepository.searchTasks(scoped);
    }

    @Transactional
    public Task updateTask(UUID organizationId, UUID taskId, UUID userId, UpdateTaskCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to update tasks");
        }
        if (command == null) {
            throw new IllegalArgumentException("UpdateTaskCommand cannot be null");
        }
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = resolveProject(organizationId, task.getProjectId(), userId);
        verifyProjectWriteAccess(project, userId);

        if (command.version() != null && task.getVersion() != null && !command.version().equals(task.getVersion())) {
            throw new jakarta.persistence.OptimisticLockException(
                    "Task " + taskId + " has version " + task.getVersion() + ", but command had " + command.version());
        }

        Task beforeSnapshot = taskActivityService != null ? TaskActivityService.snapshot(task) : null;

        if (command.title() != null) {
            if (command.title().isBlank()) {
                throw new IllegalArgumentException("Task title cannot be blank");
            }
            task.setTitle(command.title().trim());
        }
        if (command.description() != null) {
            task.setDescription(command.description());
        }
        if (command.priority() != null) {
            task.setPriority(command.priority());
        }
        if (command.taskType() != null) {
            task.setTaskType(command.taskType());
        }

        TaskStatus previousStatus = task.getStatus();
        if (command.status() != null && command.status() != previousStatus) {
            if (!previousStatus.canTransitionTo(command.status())) {
                throw new InvalidTaskStatusTransitionException(
                        "Invalid state transition from " + previousStatus + " to " + command.status());
            }
            task.setStatus(command.status());
        }

        if (Boolean.TRUE.equals(command.clearStartDate())) {
            task.setStartDate(null);
        } else if (command.startDate() != null) {
            task.setStartDate(command.startDate());
        }
        if (Boolean.TRUE.equals(command.clearDueDate())) {
            task.setDueDate(null);
        } else if (command.dueDate() != null) {
            task.setDueDate(command.dueDate());
        }
        validateScheduleDates(task.getStartDate(), task.getDueDate());

        if (Boolean.TRUE.equals(command.clearStoryPoints())) {
            task.setStoryPoints(null);
        } else if (command.storyPoints() != null) {
            task.setStoryPoints(command.storyPoints());
        }
        if (Boolean.TRUE.equals(command.clearEstimatedHours())) {
            task.setEstimatedHours(null);
        } else if (command.estimatedHours() != null) {
            task.setEstimatedHours(command.estimatedHours());
        }
        if (command.loggedHours() != null) {
            task.setLoggedHours(command.loggedHours());
        }

        if (Boolean.TRUE.equals(command.clearRequirement())) {
            task.setRequirementId(null);
        } else if (command.requirementId() != null) {
            validateRequirementForProject(project, command.requirementId());
            task.setRequirementId(command.requirementId());
        }

        if (Boolean.TRUE.equals(command.clearSprint())) {
            task.setSprintId(null);
        } else if (command.sprintId() != null) {
            validateSprintForProject(project, command.sprintId());
            task.setSprintId(command.sprintId());
        }

        if (Boolean.TRUE.equals(command.clearMilestone())) {
            task.setMilestoneId(null);
        } else if (command.milestoneId() != null) {
            validateMilestoneForProject(project, command.milestoneId());
            task.setMilestoneId(command.milestoneId());
        }

        if (Boolean.TRUE.equals(command.clearParentTask())) {
            task.setParentTaskId(null);
        } else if (command.parentTaskId() != null) {
            validateParentTaskForProject(project, task.getId(), command.parentTaskId());
            task.setParentTaskId(command.parentTaskId());
        }

        if (Boolean.TRUE.equals(command.clearAssignee())) {
            if (task.getAssigneeId() != null) {
                enforceTaskOperationPolicy(project, userId, null, true);
                task.setAssigneeId(null);
            }
        } else if (command.assigneeId() != null && !Objects.equals(command.assigneeId(), task.getAssigneeId())) {
            enforceTaskOperationPolicy(project, userId, command.assigneeId(), true);
            task.setAssigneeId(command.assigneeId());
        }

        if (command.boardRank() != null && !command.boardRank().isBlank()) {
            task.setBoardRank(command.boardRank().trim());
        }

        if (command.labelIds() != null) {
            task.setLabels(resolveLabels(project.getId(), command.labelIds()));
        }

        Instant now = Instant.now();
        String wipWarning = (command.status() != null && command.status() != previousStatus && workflowApplicationService != null)
                ? workflowApplicationService.checkWipLimitOnTransition(project.getId(), previousStatus, command.status(), false)
                : null;
        task.setUpdatedAt(now);
        Task updated = taskRepository.save(task);
        updated.setWipWarning(wipWarning);
        if (taskActivityService != null) {
            taskActivityService.recordTaskDiffs(beforeSnapshot, updated, userId, "FIELD_UPDATED");
        }

        UUID effectiveOrgId = updated.getOrganizationId() != null
                ? updated.getOrganizationId()
                : UUID.fromString("00000000-0000-0000-0000-000000000000");

        if (updated.getStatus() != previousStatus) {
            outboxService.publish(TaskStatusChangedEvent.builder()
                    .taskId(updated.getId())
                    .projectId(updated.getProjectId())
                    .workspaceId(updated.getWorkspaceId())
                    .organizationId(effectiveOrgId)
                    .taskKey(updated.getTaskKey())
                    .oldStatus(previousStatus)
                    .newStatus(updated.getStatus())
                    .timestamp(now)
                    .build(), "trace-task-status-" + updated.getId());
        }

        outboxService.publish(TaskLifecycleEvent.builder()
                .eventType("TASK_UPDATED")
                .taskId(updated.getId())
                .projectId(updated.getProjectId())
                .workspaceId(updated.getWorkspaceId())
                .organizationId(effectiveOrgId)
                .taskKey(updated.getTaskKey())
                .status(updated.getStatus())
                .priority(updated.getPriority())
                .boardRank(updated.getBoardRank())
                .actorId(userId)
                .timestamp(now)
                .build(), "trace-task-upd-" + updated.getId());
        publishBoardEvent("TASK_UPDATED", updated, userId, Map.of("title", updated.getTitle()));

        recordAudit(updated.getOrganizationId(), updated.getWorkspaceId(), userId, "TASK_UPDATED", "TASK",
                updated.getId().toString(), "UPDATE", Map.of("taskKey", updated.getTaskKey(), "status", updated.getStatus().name()));
        return updated;
    }

    @Transactional
    public void deleteTask(UUID organizationId, UUID taskId, UUID userId) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to delete tasks");
        }
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = resolveProject(organizationId, task.getProjectId(), userId);
        verifyProjectWriteAccess(project, userId);

        Instant now = Instant.now();
        task.setDeletedAt(now);
        task.setArchivedAt(now);
        task.setUpdatedAt(now);
        Task saved = taskRepository.save(task);

        UUID effectiveOrgId = saved.getOrganizationId() != null
                ? saved.getOrganizationId()
                : UUID.fromString("00000000-0000-0000-0000-000000000000");

        outboxService.publish(TaskLifecycleEvent.builder()
                .eventType("TASK_DELETED")
                .taskId(saved.getId())
                .projectId(saved.getProjectId())
                .workspaceId(saved.getWorkspaceId())
                .organizationId(effectiveOrgId)
                .taskKey(saved.getTaskKey())
                .status(saved.getStatus())
                .priority(saved.getPriority())
                .boardRank(saved.getBoardRank())
                .actorId(userId)
                .timestamp(now)
                .build(), "trace-task-del-" + saved.getId());

        recordAudit(saved.getOrganizationId(), saved.getWorkspaceId(), userId, "TASK_DELETED", "TASK",
                saved.getId().toString(), "DELETE", Map.of("taskKey", saved.getTaskKey(), "deletedAt", now.toString()));
        if (taskActivityService != null) {
            taskActivityService.recordEntry(saved, userId, "TASK_DELETED", "deletedAt", null, now.toString());
        }
        publishBoardEvent("TASK_DELETED", saved, userId, Map.of());
    }

    @Transactional
    public Task reorderTask(UUID organizationId, UUID taskId, UUID userId, ReorderTaskCommand command) {
        return reorderTask(organizationId, taskId, userId, command, false);
    }

    @Transactional
    public Task reorderTask(
            UUID organizationId,
            UUID taskId,
            UUID userId,
            ReorderTaskCommand command,
            boolean strictWip) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to reorder tasks");
        }
        if (command == null) {
            throw new IllegalArgumentException("ReorderTaskCommand cannot be null");
        }
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = resolveProject(organizationId, task.getProjectId(), userId);
        verifyProjectWriteAccess(project, userId);

        if (command.version() != null && task.getVersion() != null && !command.version().equals(task.getVersion())) {
            throw new jakarta.persistence.OptimisticLockException(
                    "Task " + taskId + " has version " + task.getVersion() + ", but command had " + command.version());
        }

        TaskStatus oldStatus = task.getStatus();
        TaskStatus targetStatus = command.status() != null ? command.status() : oldStatus;
        if (!oldStatus.canTransitionTo(targetStatus)) {
            throw new InvalidTaskStatusTransitionException(
                    "Invalid state transition from " + oldStatus + " to " + targetStatus);
        }

        String wipWarning = workflowApplicationService != null
                ? workflowApplicationService.checkWipLimitOnTransition(project.getId(), oldStatus, targetStatus, strictWip)
                : null;

        String nextBoardRank;
        if (command.boardRank() != null && !command.boardRank().isBlank()) {
            nextBoardRank = command.boardRank().trim();
        } else if (command.previousTaskId() != null || command.nextTaskId() != null) {
            List<Task> columnTasks = new ArrayList<>(
                    project.getOrganizationId() != null
                            ? taskRepository.findAllByOrganizationIdAndProjectIdAndStatus(project.getOrganizationId(), project.getId(), targetStatus)
                            : taskRepository.findAllByProjectIdAndStatus(project.getId(), targetStatus)
            );
            columnTasks.removeIf(t -> t.getId().equals(taskId));

            Task prevTask = findNeighborOrThrow(columnTasks, command.previousTaskId(), project.getId(), taskId);
            Task nextTask = findNeighborOrThrow(columnTasks, command.nextTaskId(), project.getId(), taskId);

            String prevRank = prevTask != null ? prevTask.getBoardRank() : null;
            String nextRank = nextTask != null ? nextTask.getBoardRank() : null;
            if (prevRank != null && nextRank != null && prevRank.compareTo(nextRank) >= 0) {
                rebalanceColumnRanks(columnTasks);
                prevRank = prevTask.getBoardRank();
                nextRank = nextTask.getBoardRank();
            }
            nextBoardRank = LexoRankUtil.between(prevRank, nextRank);
        } else {
            List<Task> columnTasks = project.getOrganizationId() != null
                    ? taskRepository.findAllByOrganizationIdAndProjectIdAndStatus(project.getOrganizationId(), project.getId(), targetStatus)
                    : taskRepository.findAllByProjectIdAndStatus(project.getId(), targetStatus);
            String lastRank = columnTasks.stream()
                    .filter(t -> !t.getId().equals(taskId))
                    .map(Task::getBoardRank)
                    .filter(Objects::nonNull)
                    .reduce((first, second) -> second)
                    .orElse(null);
            nextBoardRank = lastRank != null ? LexoRankUtil.after(lastRank) : LexoRankUtil.DEFAULT_RANK;
        }

        Instant now = Instant.now();
        Task beforeSnapshot = taskActivityService != null ? TaskActivityService.snapshot(task) : null;
        task.setStatus(targetStatus);
        task.setBoardRank(nextBoardRank);
        task.setUpdatedAt(now);
        Task updated = taskRepository.save(task);
        updated.setWipWarning(wipWarning);
        if (taskActivityService != null) {
            taskActivityService.recordTaskDiffs(beforeSnapshot, updated, userId, "REORDERED");
        }

        UUID effectiveOrgId = updated.getOrganizationId() != null
                ? updated.getOrganizationId()
                : UUID.fromString("00000000-0000-0000-0000-000000000000");

        if (oldStatus != targetStatus) {
            outboxService.publish(TaskStatusChangedEvent.builder()
                    .taskId(updated.getId())
                    .projectId(updated.getProjectId())
                    .workspaceId(updated.getWorkspaceId())
                    .organizationId(effectiveOrgId)
                    .taskKey(updated.getTaskKey())
                    .oldStatus(oldStatus)
                    .newStatus(targetStatus)
                    .timestamp(now)
                    .build(), "trace-task-status-" + updated.getId());
        }
        outboxService.publish(TaskLifecycleEvent.builder()
                .eventType("TASK_MOVED")
                .taskId(updated.getId())
                .projectId(updated.getProjectId())
                .workspaceId(updated.getWorkspaceId())
                .organizationId(effectiveOrgId)
                .taskKey(updated.getTaskKey())
                .status(updated.getStatus())
                .priority(updated.getPriority())
                .boardRank(updated.getBoardRank())
                .actorId(userId)
                .timestamp(now)
                .build(), "trace-task-move-" + updated.getId());
        publishBoardEvent("TASK_MOVED", updated, userId, Map.of("boardRank", nextBoardRank));

        recordAudit(updated.getOrganizationId(), updated.getWorkspaceId(), userId, "TASK_MOVED", "TASK",
                updated.getId().toString(), "REORDER",
                Map.of("taskKey", updated.getTaskKey(), "fromStatus", oldStatus.name(), "toStatus", targetStatus.name(), "boardRank", nextBoardRank));
        return updated;
    }

    @Transactional
    public List<Task> bulkUpdateTasks(UUID organizationId, UUID projectId, UUID userId, BulkUpdateTasksCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required for bulk updates");
        }
        if (command == null || command.taskIds() == null || command.taskIds().isEmpty()) {
            throw new IllegalArgumentException("At least one taskId is required");
        }
        Project project = resolveProject(organizationId, projectId, userId);

        boolean modifyingAssignee = command.assigneeId() != null || Boolean.TRUE.equals(command.clearAssignee());
        UUID targetAssigneeId = Boolean.TRUE.equals(command.clearAssignee()) ? null : command.assigneeId();
        enforceTaskOperationPolicy(project, userId, targetAssigneeId, modifyingAssignee);

        List<UUID> distinctIds = command.taskIds().stream().filter(Objects::nonNull).distinct().toList();
        List<Task> foundTasks = taskRepository.findAllByIdInAndProjectId(distinctIds, projectId);
        if (foundTasks.size() != distinctIds.size()) {
            throw new ResourceNotFoundException("One or more tasks were not found in project " + projectId);
        }

        boolean modifyingSprint = command.sprintId() != null || Boolean.TRUE.equals(command.clearSprint());
        UUID targetSprintId = Boolean.TRUE.equals(command.clearSprint()) ? null : command.sprintId();
        if (targetSprintId != null) {
            validateSprintForProject(project, targetSprintId);
        }

        List<ProjectLabel> resolvedLabels = command.labelIds() != null
                ? resolveLabels(projectId, command.labelIds())
                : null;

        Instant now = Instant.now();
        UUID effectiveOrgId = project.getOrganizationId() != null
                ? project.getOrganizationId()
                : UUID.fromString("00000000-0000-0000-0000-000000000000");

        List<Task> updatedTasks = new ArrayList<>(foundTasks.size());
        for (Task task : foundTasks) {
            Task beforeSnapshot = taskActivityService != null ? TaskActivityService.snapshot(task) : null;
            TaskStatus oldStatus = task.getStatus();
            if (command.status() != null && command.status() != oldStatus) {
                if (!oldStatus.canTransitionTo(command.status())) {
                    throw new InvalidTaskStatusTransitionException(
                            "Invalid state transition from " + oldStatus + " to " + command.status() + " for " + task.getTaskKey());
                }
                task.setStatus(command.status());
            }
            if (command.priority() != null) {
                task.setPriority(command.priority());
            }
            if (modifyingAssignee) {
                task.setAssigneeId(targetAssigneeId);
            }
            if (modifyingSprint) {
                task.setSprintId(targetSprintId);
            }
            if (resolvedLabels != null) {
                if (Boolean.TRUE.equals(command.replaceLabels()) || task.getLabels() == null) {
                    task.setLabels(resolvedLabels);
                } else {
                    Map<UUID, ProjectLabel> merged = new LinkedHashMap<>();
                    for (ProjectLabel existingLabel : task.getLabels()) {
                        merged.put(existingLabel.getId(), existingLabel);
                    }
                    for (ProjectLabel newLabel : resolvedLabels) {
                        merged.put(newLabel.getId(), newLabel);
                    }
                    task.setLabels(new ArrayList<>(merged.values()));
                }
            }
            task.setUpdatedAt(now);
            Task saved = taskRepository.save(task);
            updatedTasks.add(saved);
            if (taskActivityService != null) {
                taskActivityService.recordTaskDiffs(beforeSnapshot, saved, userId, "FIELD_UPDATED");
            }

            if (saved.getStatus() != oldStatus) {
                outboxService.publish(TaskStatusChangedEvent.builder()
                        .taskId(saved.getId())
                        .projectId(saved.getProjectId())
                        .workspaceId(saved.getWorkspaceId())
                        .organizationId(effectiveOrgId)
                        .taskKey(saved.getTaskKey())
                        .oldStatus(oldStatus)
                        .newStatus(saved.getStatus())
                        .timestamp(now)
                        .build(), "trace-task-bulk-status-" + saved.getId());
            }
            outboxService.publish(TaskLifecycleEvent.builder()
                    .eventType("TASK_UPDATED")
                    .taskId(saved.getId())
                    .projectId(saved.getProjectId())
                    .workspaceId(saved.getWorkspaceId())
                    .organizationId(effectiveOrgId)
                    .taskKey(saved.getTaskKey())
                    .status(saved.getStatus())
                    .priority(saved.getPriority())
                    .boardRank(saved.getBoardRank())
                    .actorId(userId)
                    .timestamp(now)
                    .build(), "trace-task-bulk-" + saved.getId());
            publishBoardEvent("TASK_UPDATED", saved, userId, Map.of("bulk", true));
        }

        recordAudit(project.getOrganizationId(), project.getWorkspaceId(), userId, "TASK_BULK_UPDATED", "PROJECT",
                projectId.toString(), "BULK_UPDATE", Map.of("updatedCount", updatedTasks.size()));
        return updatedTasks;
    }

    private Task findNeighborOrThrow(List<Task> columnTasks, UUID neighborId, UUID projectId, UUID movingTaskId) {
        if (neighborId == null) {
            return null;
        }
        if (neighborId.equals(movingTaskId)) {
            throw new IllegalArgumentException("Neighbor task cannot be the task being moved");
        }
        return columnTasks.stream()
                .filter(t -> t.getId().equals(neighborId))
                .findFirst()
                .orElseGet(() -> taskRepository.findById(neighborId)
                        .filter(t -> projectId.equals(t.getProjectId()))
                        .orElseThrow(() -> new ResourceNotFoundException("Neighbor task not found in project: " + neighborId)));
    }

    private void rebalanceColumnRanks(List<Task> columnTasks) {
        if (columnTasks == null || columnTasks.isEmpty()) {
            return;
        }
        String cursor = "4";
        for (Task colTask : columnTasks) {
            cursor = LexoRankUtil.after(cursor);
            colTask.setBoardRank(cursor);
            taskRepository.save(colTask);
        }
    }

    private void validateScheduleDates(Instant startDate, Instant dueDate) {
        if (startDate != null && dueDate != null && dueDate.isBefore(startDate)) {
            throw new IllegalArgumentException("Due date cannot be before start date");
        }
    }

    private List<ProjectLabel> resolveLabels(UUID projectId, List<UUID> labelIds) {
        if (labelIds == null) {
            return null;
        }
        List<UUID> distinct = labelIds.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return List.of();
        }
        if (projectLabelRepository == null) {
            return List.of();
        }
        List<ProjectLabel> found = projectLabelRepository.findAllByProjectIdAndIdIn(projectId, distinct);
        if (found.size() != distinct.size()) {
            throw new ResourceNotFoundException("One or more labels were not found in project " + projectId);
        }
        return found;
    }

    private void validateRequirementForProject(Project project, UUID requirementId) {
        Requirement req = project.getOrganizationId() != null
                ? requirementRepository.findByIdAndOrganizationId(requirementId, project.getOrganizationId())
                .orElseThrow(() -> new ResourceNotFoundException("Requirement not found: id=" + requirementId))
                : requirementRepository.findById(requirementId)
                .orElseThrow(() -> new ResourceNotFoundException("Requirement not found: id=" + requirementId));
        if (!req.getProjectId().equals(project.getId())) {
            throw new IllegalArgumentException("Requirement does not belong to project " + project.getId());
        }
    }

    private void validateSprintForProject(Project project, UUID sprintId) {
        if (sprintId == null || sprintRepository == null) {
            return;
        }
        Sprint sprint = sprintRepository.findById(sprintId)
                .filter(s -> s.getProjectId().equals(project.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Sprint not found in project: id=" + sprintId));
        if (sprint.getStatus() == SprintStatus.COMPLETED) {
            throw new ResourceConflictException("Cannot assign tasks to an already completed sprint");
        }
    }

    private void validateMilestoneForProject(Project project, UUID milestoneId) {
        if (milestoneId == null || milestoneRepository == null) {
            return;
        }
        milestoneRepository.findById(milestoneId)
                .filter(m -> m.getProjectId().equals(project.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Milestone not found in project: id=" + milestoneId));
    }

    private void validateParentTaskForProject(Project project, UUID currentTaskId, UUID parentTaskId) {
        if (parentTaskId == null) {
            return;
        }
        if (currentTaskId != null && currentTaskId.equals(parentTaskId)) {
            throw new IllegalArgumentException("A task cannot be its own parent");
        }
        Task parent = taskRepository.findById(parentTaskId)
                .filter(t -> project.getId().equals(t.getProjectId()))
                .orElseThrow(() -> new ResourceNotFoundException("Parent task not found in project: id=" + parentTaskId));
        if (currentTaskId == null) {
            return;
        }
        Set<UUID> visited = new LinkedHashSet<>();
        visited.add(currentTaskId);
        UUID cursor = parent.getId();
        while (cursor != null) {
            if (!visited.add(cursor)) {
                throw new ResourceConflictException("Assigning parent task would create a circular subtask hierarchy");
            }
            Optional<Task> ancestor = cursor.equals(parent.getId())
                    ? Optional.of(parent)
                    : taskRepository.findById(cursor);
            cursor = ancestor.map(Task::getParentTaskId).orElse(null);
        }
    }

    private void recordAudit(
            UUID organizationId,
            UUID workspaceId,
            UUID actorId,
            String eventType,
            String entityType,
            String entityId,
            String action,
            Map<String, Object> metadata) {
        if (auditService != null) {
            auditService.recordEvent(
                    organizationId,
                    workspaceId,
                    actorId != null ? actorId.toString() : null,
                    eventType,
                    entityType,
                    entityId,
                    action,
                    "SUCCESS",
                    metadata
            );
        }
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

        Task beforeSnapshot = taskActivityService != null ? TaskActivityService.snapshot(existing) : null;
        existing.setAssigneeId(targetAssigneeId);
        existing.setUpdatedAt(Instant.now());
        Task saved = taskRepository.save(existing);
        if (taskActivityService != null) {
            taskActivityService.recordTaskDiffs(beforeSnapshot, saved, actorUserId, "ASSIGNED");
        }
        publishBoardEvent("TASK_UPDATED", saved, actorUserId, Map.of());
        return saved;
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

    @Transactional(readOnly = true)
    public TaskResponse toTaskResponse(Task task) {
        return toTaskResponse(task, null, null, null);
    }

    @Transactional(readOnly = true)
    public TaskResponse toTaskResponse(Task task, String requirementKey, Integer linkedPrNumber, String branchName) {
        if (task == null) {
            return null;
        }
        String assigneeName = resolveAssigneeDisplayName(task.getAssigneeId());
        TaskRepository.SubtaskCount counts = resolveSingleSubtaskCount(task);
        return TaskResponse.from(
                task, requirementKey, linkedPrNumber, branchName, assigneeName, null,
                task.getWipWarning(), counts.total(), counts.done());
    }

    public TaskResponse toTaskResponse(
            Task task,
            String requirementKey,
            Integer linkedPrNumber,
            String branchName,
            String preResolvedAssigneeName) {
        TaskRepository.SubtaskCount counts = resolveSingleSubtaskCount(task);
        return toTaskResponse(
                task, requirementKey, linkedPrNumber, branchName, preResolvedAssigneeName,
                counts.total(), counts.done());
    }

    public TaskResponse toTaskResponse(
            Task task,
            String requirementKey,
            Integer linkedPrNumber,
            String branchName,
            String preResolvedAssigneeName,
            Integer subtaskTotal,
            Integer subtaskDone) {
        if (task == null) {
            return null;
        }
        String assigneeName = preResolvedAssigneeName;
        if (assigneeName == null && task.getAssigneeId() != null) {
            assigneeName = resolveAssigneeDisplayName(task.getAssigneeId());
        }
        return TaskResponse.from(
                task, requirementKey, linkedPrNumber, branchName, assigneeName, null,
                task.getWipWarning(), subtaskTotal, subtaskDone);
    }

    @Transactional(readOnly = true)
    public List<TaskResponse> buildTaskResponses(
            UUID projectId,
            UUID orgId,
            List<Task> tasks,
            boolean fullProjectTaskListLoaded) {
        Map<UUID, String> reqKeyMap = new HashMap<>();
        if (requirementRepository != null) {
            try {
                List<Requirement> reqs = orgId != null
                        ? requirementRepository.findAllByOrganizationIdAndProjectId(orgId, projectId)
                        : requirementRepository.findAllByProjectId(projectId);
                if (reqs != null) {
                    for (Requirement r : reqs) {
                        reqKeyMap.put(r.getId(), r.getIdentifier());
                    }
                }
            } catch (Exception ex) {
                log.debug("Optional lookup skipped: {}", ex.getMessage());
            }
        }

        Map<UUID, List<CodeLink>> codeLinksByTaskId = new HashMap<>();
        if (codeLinkRepository != null && !tasks.isEmpty()) {
            try {
                List<UUID> taskIds = tasks.stream().map(Task::getId).toList();
                List<CodeLink> allLinks = orgId != null
                        ? codeLinkRepository.findAllByOrganizationIdAndTaskIdIn(orgId, taskIds)
                        : codeLinkRepository.findAllByTaskIdIn(taskIds);
                if (allLinks != null) {
                    for (CodeLink link : allLinks) {
                        codeLinksByTaskId
                                .computeIfAbsent(link.getTaskId(), ignored -> new ArrayList<>())
                                .add(link);
                    }
                }
            } catch (Exception ex) {
                log.debug("Optional batched code link lookup skipped: {}", ex.getMessage());
            }
        }

        List<UUID> assigneeIds = tasks.stream()
                .map(Task::getAssigneeId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<UUID, String> assigneeNamesById = resolveAssigneeDisplayNames(assigneeIds);

        Map<UUID, TaskRepository.SubtaskCount> subtaskCounts = new HashMap<>();
        if (fullProjectTaskListLoaded) {
            Map<UUID, int[]> acc = new HashMap<>();
            for (Task t : tasks) {
                if (t.getParentTaskId() != null) {
                    int[] pair = acc.computeIfAbsent(t.getParentTaskId(), ignored -> new int[2]);
                    pair[0]++;
                    if (t.getStatus() == TaskStatus.DONE) {
                        pair[1]++;
                    }
                }
            }
            for (Map.Entry<UUID, int[]> entry : acc.entrySet()) {
                subtaskCounts.put(entry.getKey(),
                        new TaskRepository.SubtaskCount(entry.getValue()[0], entry.getValue()[1]));
            }
        } else if (!tasks.isEmpty()) {
            List<UUID> taskIds = tasks.stream().map(Task::getId).toList();
            subtaskCounts.putAll(getSubtaskCountsForTasks(projectId, taskIds));
        }

        return tasks.stream()
                .map(t -> {
                    String reqKey = t.getRequirementId() != null ? reqKeyMap.get(t.getRequirementId()) : null;
                    String branchName = null;
                    Integer linkedPrNumber = null;

                    List<CodeLink> links = codeLinksByTaskId.getOrDefault(t.getId(), List.of());
                    for (CodeLink link : links) {
                        if (link.getLinkType() == CodeLinkType.BRANCH && link.getExternalRef() != null) {
                            branchName = link.getExternalRef();
                        } else if (link.getLinkType() == CodeLinkType.PULL_REQUEST && link.getExternalRef() != null) {
                            String ref = link.getExternalRef();
                            String digits = ref.replaceAll("[^0-9]", "");
                            if (!digits.isBlank()) {
                                try {
                                    linkedPrNumber = Integer.parseInt(digits);
                                } catch (NumberFormatException ignored) {
                                }
                            }
                        }
                    }

                    String assigneeName = t.getAssigneeId() != null ? assigneeNamesById.get(t.getAssigneeId()) : null;
                    TaskRepository.SubtaskCount count = subtaskCounts.getOrDefault(
                            t.getId(), new TaskRepository.SubtaskCount(0, 0));
                    return toTaskResponse(
                            t, reqKey, linkedPrNumber, branchName, assigneeName, count.total(), count.done());
                })
                .collect(Collectors.toList());
    }

    private void publishBoardEvent(String eventType, Task task, UUID actorId, Map<String, Object> payload) {
        if (eventStreamService != null && task != null) {
            eventStreamService.publish(new ProjectBoardEvent(
                    eventType,
                    task.getProjectId(),
                    task.getId(),
                    task.getTaskKey(),
                    task.getStatus() != null ? task.getStatus().name() : null,
                    actorId,
                    payload != null ? payload : Map.of(),
                    Instant.now()
            ));
        }
    }

    @Transactional(readOnly = true)
    public Map<UUID, TaskRepository.SubtaskCount> getSubtaskCountsForTasks(UUID projectId, Collection<UUID> taskIds) {
        if (projectId == null || taskIds == null || taskIds.isEmpty()) {
            return Map.of();
        }
        return taskRepository.findSubtaskCountsByParentIds(projectId, taskIds);
    }

    private TaskRepository.SubtaskCount resolveSingleSubtaskCount(Task task) {
        if (task == null || task.getId() == null || task.getProjectId() == null) {
            return new TaskRepository.SubtaskCount(0, 0);
        }
        Map<UUID, TaskRepository.SubtaskCount> map =
                taskRepository.findSubtaskCountsByParentIds(task.getProjectId(), List.of(task.getId()));
        return map.getOrDefault(task.getId(), new TaskRepository.SubtaskCount(0, 0));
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
