package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.command.AddWatcherCommand;
import com.forgeai.project.application.command.CreateCommentCommand;
import com.forgeai.project.application.command.UpdateCommentCommand;
import com.forgeai.project.application.service.TaskCollaborationApplicationService;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.infrastructure.security.TenantContext;
import com.forgeai.project.presentation.dto.TaskActivityLogResponse;
import com.forgeai.project.presentation.dto.TaskAttachmentResponse;
import com.forgeai.project.presentation.dto.TaskCommentResponse;
import com.forgeai.project.presentation.dto.TaskWatcherResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tasks/{taskId}")
@RequiredArgsConstructor
public class TaskCollaborationController {

    private final TaskCollaborationApplicationService collaborationService;

    @PostMapping("/comments")
    public ResponseEntity<TaskCommentResponse> addComment(
            @PathVariable UUID taskId,
            @Valid @RequestBody CreateCommentCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to post comments");
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(collaborationService.addComment(orgId, taskId, userId, command));
    }

    @GetMapping("/comments")
    public ResponseEntity<List<TaskCommentResponse>> listComments(@PathVariable UUID taskId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        return ResponseEntity.ok(collaborationService.listComments(orgId, taskId, userId));
    }

    @PatchMapping("/comments/{commentId}")
    public ResponseEntity<TaskCommentResponse> updateComment(
            @PathVariable UUID taskId,
            @PathVariable UUID commentId,
            @Valid @RequestBody UpdateCommentCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to update comments");
        }
        return ResponseEntity.ok(collaborationService.updateComment(orgId, taskId, commentId, userId, command));
    }

    @DeleteMapping("/comments/{commentId}")
    public ResponseEntity<Void> deleteComment(
            @PathVariable UUID taskId,
            @PathVariable UUID commentId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to delete comments");
        }
        collaborationService.deleteComment(orgId, taskId, commentId, userId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/watchers")
    public ResponseEntity<TaskWatcherResponse> addWatcher(
            @PathVariable UUID taskId,
            @RequestBody(required = false) AddWatcherCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to watch tasks");
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(collaborationService.addWatcher(orgId, taskId, userId, command));
    }

    @DeleteMapping("/watchers/me")
    public ResponseEntity<Void> removeSelfWatcher(@PathVariable UUID taskId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to unwatch tasks");
        }
        collaborationService.removeSelfWatcher(orgId, taskId, userId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/watchers")
    public ResponseEntity<List<TaskWatcherResponse>> listWatchers(@PathVariable UUID taskId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        return ResponseEntity.ok(collaborationService.listWatchers(orgId, taskId, userId));
    }

    @GetMapping("/activity")
    public ResponseEntity<List<TaskActivityLogResponse>> listActivity(@PathVariable UUID taskId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        return ResponseEntity.ok(collaborationService.listActivity(orgId, taskId, userId));
    }

    @PostMapping(value = "/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<TaskAttachmentResponse> uploadAttachment(
            @PathVariable UUID taskId,
            @RequestPart("file") MultipartFile file) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to upload attachments");
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(collaborationService.uploadAttachment(orgId, taskId, userId, file));
    }

    @GetMapping("/attachments")
    public ResponseEntity<List<TaskAttachmentResponse>> listAttachments(@PathVariable UUID taskId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        return ResponseEntity.ok(collaborationService.listAttachments(orgId, taskId, userId));
    }

    @GetMapping("/attachments/{attachmentId}/download")
    public ResponseEntity<Resource> downloadAttachment(
            @PathVariable UUID taskId,
            @PathVariable UUID attachmentId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        TaskCollaborationApplicationService.DownloadedAttachment downloaded =
                collaborationService.downloadAttachment(orgId, taskId, attachmentId, userId);

        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(downloaded.contentType());
        } catch (Exception ex) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(
                ContentDisposition.attachment().filename(downloaded.fileName(), StandardCharsets.UTF_8).build());
        return ResponseEntity.ok()
                .headers(headers)
                .contentLength(downloaded.sizeBytes())
                .contentType(mediaType)
                .body(new ByteArrayResource(downloaded.content()));
    }

    @DeleteMapping("/attachments/{attachmentId}")
    public ResponseEntity<Void> deleteAttachment(
            @PathVariable UUID taskId,
            @PathVariable UUID attachmentId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to delete attachments");
        }
        collaborationService.deleteAttachment(orgId, taskId, attachmentId, userId);
        return ResponseEntity.noContent().build();
    }
}
