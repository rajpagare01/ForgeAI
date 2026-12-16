package com.forgeai.project.application.service;

import com.forgeai.project.application.command.UpdateWorkflowCommand;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.exception.ResourceConflictException;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.ProjectWorkflowColumn;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.repository.ProjectWorkflowColumnRepository;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.presentation.dto.ProjectBoardEvent;
import com.forgeai.project.presentation.dto.WorkflowColumnResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectWorkflowApplicationService {

    private final ProjectWorkflowColumnRepository workflowColumnRepository;
    private final TaskRepository taskRepository;

    @Autowired(required = false)
    private SpringDataWorkspaceRepository workspaceRepository;

    @Autowired(required = false)
    private IdentityServiceClient identityServiceClient;

    @Autowired(required = false)
    private AuditService auditService;

    @Autowired(required = false)
    private ProjectEventStreamService eventStreamService;

    @Transactional
    public void ensureDefaultWorkflowSeeded(Project project) {
        if (project == null || project.getId() == null) {
            return;
        }
        List<ProjectWorkflowColumn> existing = workflowColumnRepository.findAllByProjectId(project.getId());
        if (!existing.isEmpty()) {
            return;
        }
        Instant now = Instant.now();
        List<ProjectWorkflowColumn> defaults = List.of(
                buildDefault(project, TaskStatus.TODO, "To Do", 0, false, now),
                buildDefault(project, TaskStatus.IN_PROGRESS, "In Progress", 1, false, now),
                buildDefault(project, TaskStatus.IN_REVIEW, "In Review", 2, false, now),
                buildDefault(project, TaskStatus.BLOCKED, "Blocked", 3, false, now),
                buildDefault(project, TaskStatus.DONE, "Done", 4, true, now)
        );
        workflowColumnRepository.saveAll(defaults);
    }

    @Transactional
    public List<WorkflowColumnResponse> getWorkflow(Project project) {
        ensureDefaultWorkflowSeeded(project);
        List<ProjectWorkflowColumn> columns = workflowColumnRepository.findAllByProjectId(project.getId());
        return columns.stream()
                .map(col -> WorkflowColumnResponse.from(
                        col,
                        taskRepository.countActiveByProjectIdAndStatus(project.getId(), col.getStatusKey())))
                .toList();
    }

    @Transactional
    public List<WorkflowColumnResponse> updateWorkflow(
            Project project,
            UUID userId,
            UpdateWorkflowCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to update workflow");
        }
        TaskApplicationService.verifyProjectWriteAccess(
                project, userId, workspaceRepository, identityServiceClient);

        ensureDefaultWorkflowSeeded(project);
        List<ProjectWorkflowColumn> existing = workflowColumnRepository.findAllByProjectId(project.getId());
        Map<TaskStatus, ProjectWorkflowColumn> existingByStatus = new EnumMap<>(TaskStatus.class);
        for (ProjectWorkflowColumn col : existing) {
            existingByStatus.put(col.getStatusKey(), col);
        }

        Set<TaskStatus> seen = EnumSet.noneOf(TaskStatus.class);
        Instant now = Instant.now();
        List<ProjectWorkflowColumn> updated = new ArrayList<>();

        for (UpdateWorkflowCommand.WorkflowColumnInput input : command.columns()) {
            if (!seen.add(input.statusKey())) {
                throw new IllegalArgumentException("Duplicate workflow column statusKey: " + input.statusKey());
            }
            ProjectWorkflowColumn col = existingByStatus.getOrDefault(
                    input.statusKey(),
                    ProjectWorkflowColumn.builder()
                            .projectId(project.getId())
                            .workspaceId(project.getWorkspaceId())
                            .organizationId(project.getOrganizationId())
                            .statusKey(input.statusKey())
                            .createdAt(now)
                            .build()
            );
            col.setDisplayName(input.displayName().trim());
            col.setPosition(input.position());
            col.setWipLimit(input.wipLimit());
            col.setTerminal(input.isTerminal() != null ? input.isTerminal() : input.statusKey() == TaskStatus.DONE);
            col.setUpdatedAt(now);
            updated.add(col);
        }

        List<ProjectWorkflowColumn> saved = workflowColumnRepository.saveAll(updated);

        if (auditService != null) {
            auditService.recordEvent(
                    project.getOrganizationId(),
                    project.getWorkspaceId(),
                    userId.toString(),
                    "PROJECT_WORKFLOW_UPDATED",
                    "PROJECT_WORKFLOW",
                    project.getId().toString(),
                    "UPDATE",
                    "SUCCESS",
                    Map.of("columnCount", saved.size())
            );
        }
        if (eventStreamService != null) {
            eventStreamService.publish(new ProjectBoardEvent(
                    "WORKFLOW_UPDATED",
                    project.getId(),
                    project.getId(),
                    null,
                    null,
                    userId,
                    Map.of("columnCount", saved.size()),
                    now
            ));
        }

        return saved.stream()
                .sorted(Comparator.comparingInt(ProjectWorkflowColumn::getPosition))
                .map(col -> WorkflowColumnResponse.from(
                        col,
                        taskRepository.countActiveByProjectIdAndStatus(project.getId(), col.getStatusKey())))
                .toList();
    }

    @Transactional(readOnly = true)
    public String checkWipLimitOnTransition(
            UUID projectId,
            TaskStatus currentStatus,
            TaskStatus targetStatus,
            boolean strict) {
        if (projectId == null || targetStatus == null || targetStatus == currentStatus) {
            return null;
        }
        Optional<ProjectWorkflowColumn> colOpt =
                workflowColumnRepository.findByProjectIdAndStatusKey(projectId, targetStatus);
        if (colOpt.isEmpty()) {
            return null;
        }
        ProjectWorkflowColumn col = colOpt.get();
        Integer wipLimit = col.getWipLimit();
        if (wipLimit == null || wipLimit < 1) {
            return null;
        }
        long currentCount = taskRepository.countActiveByProjectIdAndStatus(projectId, targetStatus);
        if (currentCount >= wipLimit) {
            String message = String.format(
                    "WIP limit exceeded for column '%s' (%s): %d/%d active tasks",
                    col.getDisplayName(), targetStatus.name(), currentCount + 1, wipLimit);
            if (strict) {
                throw new ResourceConflictException(message);
            }
            return message;
        }
        return null;
    }

    private ProjectWorkflowColumn buildDefault(
            Project project,
            TaskStatus status,
            String name,
            int pos,
            boolean terminal,
            Instant now) {
        return ProjectWorkflowColumn.builder()
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(project.getOrganizationId())
                .statusKey(status)
                .displayName(name)
                .position(pos)
                .wipLimit(null)
                .terminal(terminal)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }
}
