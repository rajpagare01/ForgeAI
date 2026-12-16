package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.command.AssignTaskCommand;
import com.forgeai.project.application.command.CreateTaskDependencyCommand;
import com.forgeai.project.application.command.LinkCodeArtifactCommand;
import com.forgeai.project.application.command.ReorderTaskCommand;
import com.forgeai.project.application.command.UpdateTaskCommand;
import com.forgeai.project.application.command.UpdateTaskStatusCommand;
import com.forgeai.project.application.service.TaskApplicationService;
import com.forgeai.project.application.service.TaskDependencyApplicationService;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.model.CodeLink;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.infrastructure.security.TenantContext;
import com.forgeai.project.presentation.dto.CodeLinkResponse;
import com.forgeai.project.presentation.dto.TaskDependencyResponse;
import com.forgeai.project.presentation.dto.TaskResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/api/v1/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskApplicationService taskApplicationService;

    @Autowired(required = false)
    private TaskDependencyApplicationService taskDependencyApplicationService;

    @GetMapping("/{taskId}")
    public ResponseEntity<TaskResponse> getTask(@PathVariable UUID taskId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        Task task = taskApplicationService.getTaskById(orgId, taskId, userId);
        return ResponseEntity.ok(taskApplicationService.toTaskResponse(task));
    }

    @PatchMapping("/{taskId}")
    public ResponseEntity<TaskResponse> updateTask(
            @PathVariable UUID taskId,
            @Valid @RequestBody UpdateTaskCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to update tasks");
        }
        Task updated = taskApplicationService.updateTask(orgId, taskId, userId, command);
        return ResponseEntity.ok(taskApplicationService.toTaskResponse(updated));
    }

    @DeleteMapping("/{taskId}")
    public ResponseEntity<Void> deleteTask(@PathVariable UUID taskId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to delete tasks");
        }
        taskApplicationService.deleteTask(orgId, taskId, userId);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{taskId}/reorder")
    public ResponseEntity<TaskResponse> reorderTask(
            @PathVariable UUID taskId,
            @RequestParam(required = false) Boolean strictWip,
            @RequestHeader(value = "X-Enforce-Wip-Limit", required = false) Boolean strictWipHeader,
            @Valid @RequestBody ReorderTaskCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to reorder tasks");
        }
        boolean strict = Boolean.TRUE.equals(strictWip) || Boolean.TRUE.equals(strictWipHeader);
        Task reordered = taskApplicationService.reorderTask(orgId, taskId, userId, command, strict);
        return ResponseEntity.ok(taskApplicationService.toTaskResponse(reordered));
    }

    @PatchMapping("/{taskId}/status")
    public ResponseEntity<TaskResponse> updateStatus(
            @PathVariable UUID taskId,
            @RequestParam(required = false) Boolean strictWip,
            @RequestHeader(value = "X-Enforce-Wip-Limit", required = false) Boolean strictWipHeader,
            @Valid @RequestBody UpdateTaskStatusCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to update task status");
        }
        boolean strict = Boolean.TRUE.equals(strictWip) || Boolean.TRUE.equals(strictWipHeader);
        Task task = taskApplicationService.updateTaskStatus(orgId, taskId, userId, command, strict);
        return ResponseEntity.ok(taskApplicationService.toTaskResponse(task));
    }

    @PatchMapping("/{taskId}/assignee")
    public ResponseEntity<TaskResponse> assignTask(
            @PathVariable UUID taskId,
            @RequestBody(required = false) AssignTaskCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to assign tasks");
        }
        AssignTaskCommand effectiveCommand = command != null ? command : new AssignTaskCommand(null, null);
        Task task = taskApplicationService.assignTask(orgId, taskId, userId, effectiveCommand);
        return ResponseEntity.ok(taskApplicationService.toTaskResponse(task));
    }

    @PostMapping("/{taskId}/links")
    public ResponseEntity<CodeLinkResponse> linkCodeArtifact(
            @PathVariable UUID taskId,
            @Valid @RequestBody LinkCodeArtifactCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to link code artifacts");
        }
        CodeLink link = taskApplicationService.linkCodeArtifact(orgId, taskId, userId, command);
        return ResponseEntity.status(HttpStatus.CREATED).body(CodeLinkResponse.from(link));
    }

    @GetMapping("/{taskId}/links")
    public ResponseEntity<List<CodeLinkResponse>> getCodeLinks(@PathVariable UUID taskId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        List<CodeLinkResponse> list = taskApplicationService.getCodeLinksForTask(orgId, taskId, userId).stream()
                .map(CodeLinkResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(list);
    }

    @PostMapping("/{taskId}/dependencies")
    public ResponseEntity<TaskDependencyResponse> addDependency(
            @PathVariable UUID taskId,
            @Valid @RequestBody CreateTaskDependencyCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to add task dependencies");
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(taskDependencyApplicationService.addDependency(orgId, taskId, userId, command));
    }

    @GetMapping("/{taskId}/dependencies")
    public ResponseEntity<List<TaskDependencyResponse>> listDependencies(@PathVariable UUID taskId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        return ResponseEntity.ok(taskDependencyApplicationService.listDependencies(orgId, taskId, userId));
    }

    @DeleteMapping("/{taskId}/dependencies/{dependencyId}")
    public ResponseEntity<Void> deleteDependency(
            @PathVariable UUID taskId,
            @PathVariable UUID dependencyId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to delete task dependencies");
        }
        taskDependencyApplicationService.deleteDependency(orgId, taskId, dependencyId, userId);
        return ResponseEntity.noContent().build();
    }
}
