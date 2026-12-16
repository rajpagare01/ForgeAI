package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.command.UpdateWorkflowCommand;
import com.forgeai.project.application.service.ProjectAnalyticsService;
import com.forgeai.project.application.service.ProjectEventStreamService;
import com.forgeai.project.application.service.ProjectWorkflowApplicationService;
import com.forgeai.project.application.service.TaskApplicationService;
import com.forgeai.project.application.service.TaskExportService;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.model.TaskType;
import com.forgeai.project.domain.repository.TaskSearchCriteria;
import com.forgeai.project.infrastructure.security.TenantContext;
import com.forgeai.project.presentation.dto.ProjectAnalyticsResponse;
import com.forgeai.project.presentation.dto.TaskResponse;
import com.forgeai.project.presentation.dto.WorkflowColumnResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@RequiredArgsConstructor
public class ProjectWorkflowAndAnalyticsController {

    private final TaskApplicationService taskApplicationService;
    private final ProjectWorkflowApplicationService workflowApplicationService;
    private final ProjectEventStreamService eventStreamService;
    private final ProjectAnalyticsService analyticsService;
    private final TaskExportService exportService;

    @GetMapping("/workflow")
    public ResponseEntity<List<WorkflowColumnResponse>> getWorkflow(@PathVariable UUID projectId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        Project project = taskApplicationService.resolveProject(orgId, projectId, userId);
        return ResponseEntity.ok(workflowApplicationService.getWorkflow(project));
    }

    @PutMapping("/workflow")
    public ResponseEntity<List<WorkflowColumnResponse>> updateWorkflow(
            @PathVariable UUID projectId,
            @Valid @RequestBody UpdateWorkflowCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to update workflow");
        }
        Project project = taskApplicationService.resolveProject(orgId, projectId, userId);
        return ResponseEntity.ok(workflowApplicationService.updateWorkflow(project, userId, command));
    }

    @GetMapping(value = "/events/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamEvents(@PathVariable UUID projectId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        Project project = taskApplicationService.resolveProject(orgId, projectId, userId);
        return eventStreamService.subscribe(project.getId());
    }

    @GetMapping("/analytics")
    public ResponseEntity<ProjectAnalyticsResponse> getAnalytics(@PathVariable UUID projectId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        return ResponseEntity.ok(analyticsService.getAnalytics(orgId, projectId, userId));
    }

    @GetMapping("/tasks/export")
    public ResponseEntity<byte[]> exportTasks(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(required = false) TaskStatus status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) TaskPriority priority,
            @RequestParam(required = false) TaskType taskType,
            @RequestParam(required = false) UUID assigneeId,
            @RequestParam(required = false) UUID labelId,
            @RequestParam(required = false) UUID sprintId,
            @RequestParam(required = false) Boolean backlogOnly,
            @RequestParam(required = false) UUID milestoneId,
            @RequestParam(required = false) Boolean overdue,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();

        TaskSearchCriteria criteria = TaskSearchCriteria.builder()
                .query(q)
                .status(status)
                .priority(priority)
                .taskType(taskType)
                .assigneeId(assigneeId)
                .labelId(labelId)
                .sprintId(sprintId)
                .backlogOnly(backlogOnly)
                .milestoneId(milestoneId)
                .overdue(overdue)
                .sortBy(sortBy)
                .sortDir(sortDir)
                .build();

        List<Task> tasks = !criteria.hasFilters()
                ? taskApplicationService.listTasks(orgId, projectId, userId, status)
                : taskApplicationService.searchTasks(orgId, projectId, userId, criteria).items();
        List<TaskResponse> responses = taskApplicationService.buildTaskResponses(
                projectId, orgId, tasks, !criteria.hasFilters() && status == null);

        HttpHeaders headers = new HttpHeaders();
        if ("json".equalsIgnoreCase(format)) {
            String json = exportService.toJson(responses);
            headers.setContentDisposition(
                    ContentDisposition.attachment().filename("project-tasks.json", StandardCharsets.UTF_8).build());
            return ResponseEntity.ok()
                    .headers(headers)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json.getBytes(StandardCharsets.UTF_8));
        }

        if (!"csv".equalsIgnoreCase(format)) {
            throw new IllegalArgumentException("Unsupported export format '" + format + "'. Supported formats: csv, json");
        }
        String csv = exportService.toCsv(responses);
        headers.setContentDisposition(
                ContentDisposition.attachment().filename("project-tasks.csv", StandardCharsets.UTF_8).build());
        return ResponseEntity.ok()
                .headers(headers)
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
