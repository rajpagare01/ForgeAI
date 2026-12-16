package com.forgeai.project.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.application.command.AddWatcherCommand;
import com.forgeai.project.application.command.CreateCommentCommand;
import com.forgeai.project.application.command.UpdateCommentCommand;
import com.forgeai.project.domain.event.TaskCommentedEvent;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.exception.ResourceNotFoundException;
import com.forgeai.project.domain.model.*;
import com.forgeai.project.domain.repository.*;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentContextDto;
import com.forgeai.project.infrastructure.outbox.OutboxService;
import com.forgeai.project.presentation.dto.ProjectBoardEvent;
import com.forgeai.project.presentation.dto.TaskActivityLogResponse;
import com.forgeai.project.presentation.dto.TaskAttachmentResponse;
import com.forgeai.project.presentation.dto.TaskCommentResponse;
import com.forgeai.project.presentation.dto.TaskWatcherResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskCollaborationApplicationService {

    public static final long MAX_ATTACHMENT_SIZE_BYTES = 10L * 1024L * 1024L;

    private static final Pattern MENTION_PATTERN = Pattern.compile("(?<![A-Za-z0-9._-])@([A-Za-z0-9._-]{2,64})");
    private static final Set<String> BLOCKED_EXTENSIONS = Set.of(
            "exe", "bat", "cmd", "sh", "ps1", "msi", "dll", "vbs", "js", "jar", "com", "scr", "hta"
    );
    private static final Set<String> BLOCKED_MIME_TYPES = Set.of(
            "application/x-msdownload",
            "application/x-dosexec",
            "application/x-sh",
            "application/x-shellscript",
            "application/x-executable",
            "text/javascript",
            "application/javascript",
            "application/x-bat"
    );

    private final TaskCommentRepository commentRepository;
    private final TaskWatcherRepository watcherRepository;
    private final TaskAttachmentRepository attachmentRepository;
    private final AttachmentStoragePort attachmentStoragePort;
    private final TaskActivityService taskActivityService;
    private final TaskRepository taskRepository;
    private final TaskApplicationService taskApplicationService;
    private final OutboxService outboxService;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private IdentityServiceClient identityServiceClient;

    @Autowired(required = false)
    private AuditService auditService;

    @Autowired(required = false)
    private ProjectEventStreamService eventStreamService;

    public record DownloadedAttachment(
            String fileName,
            String contentType,
            long sizeBytes,
            byte[] content
    ) {}

    @Transactional
    public TaskCommentResponse addComment(
            UUID organizationId,
            UUID taskId,
            UUID userId,
            CreateCommentCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to post comments");
        }
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = taskApplicationService.resolveProject(organizationId, task.getProjectId(), userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        List<String> mentions = extractMentions(command.body());
        String mentionsJson = serializeMentions(mentions);
        Instant now = Instant.now();

        TaskComment comment = TaskComment.builder()
                .taskId(task.getId())
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(project.getOrganizationId())
                .authorId(userId)
                .body(command.body().trim())
                .mentionsJson(mentionsJson)
                .createdAt(now)
                .updatedAt(now)
                .build();

        TaskComment saved = commentRepository.save(comment);

        UUID effectiveOrgId = project.getOrganizationId() != null
                ? project.getOrganizationId()
                : UUID.fromString("00000000-0000-0000-0000-000000000000");
        outboxService.publish(TaskCommentedEvent.builder()
                .commentId(saved.getId())
                .taskId(task.getId())
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(effectiveOrgId)
                .taskKey(task.getTaskKey())
                .authorId(userId)
                .mentions(mentions)
                .timestamp(now)
                .build(), "trace-comment-" + saved.getId());

        taskActivityService.recordEntry(task, userId, "COMMENT_ADDED", "comment", null, abbreviate(saved.getBody(), 120));
        if (eventStreamService != null) {
            eventStreamService.publish(new ProjectBoardEvent(
                    "COMMENT_ADDED",
                    project.getId(),
                    saved.getId(),
                    task.getTaskKey(),
                    task.getStatus() != null ? task.getStatus().name() : null,
                    userId,
                    Map.of("taskId", task.getId(), "mentions", mentions),
                    now
            ));
        }
        recordAudit(project, userId, "TASK_COMMENT_ADDED", "TASK_COMMENT", saved.getId().toString(), "CREATE",
                Map.of("taskId", taskId.toString(), "mentionCount", mentions.size()));

        Map<UUID, String> names = taskApplicationService.resolveAssigneeDisplayNames(List.of(userId));
        return TaskCommentResponse.from(saved, names.get(userId), mentions);
    }

    @Transactional(readOnly = true)
    public List<TaskCommentResponse> listComments(UUID organizationId, UUID taskId, UUID userId) {
        Task task = taskApplicationService.getTaskById(organizationId, taskId, userId);
        List<TaskComment> comments = commentRepository.findActiveByTaskId(task.getId());
        if (comments.isEmpty()) {
            return List.of();
        }
        List<UUID> authorIds = comments.stream().map(TaskComment::getAuthorId).distinct().toList();
        Map<UUID, String> authorNames = taskApplicationService.resolveAssigneeDisplayNames(authorIds);
        return comments.stream()
                .map(c -> TaskCommentResponse.from(c, authorNames.get(c.getAuthorId()), deserializeMentions(c.getMentionsJson())))
                .toList();
    }

    @Transactional
    public TaskCommentResponse updateComment(
            UUID organizationId,
            UUID taskId,
            UUID commentId,
            UUID userId,
            UpdateCommentCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to edit comments");
        }
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = taskApplicationService.resolveProject(organizationId, task.getProjectId(), userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        TaskComment comment = commentRepository.findById(commentId)
                .filter(c -> taskId.equals(c.getTaskId()) && project.getId().equals(c.getProjectId()))
                .orElseThrow(() -> new ResourceNotFoundException("Comment not found: id=" + commentId));

        if (!comment.getAuthorId().equals(userId) && !isOrgAdminOrOwner(project, userId)) {
            throw new AccessDeniedException("Only the comment author or an organization admin can edit this comment");
        }

        List<String> mentions = extractMentions(command.body());
        comment.setBody(command.body().trim());
        comment.setMentionsJson(serializeMentions(mentions));
        comment.setUpdatedAt(Instant.now());

        TaskComment saved = commentRepository.save(comment);
        recordAudit(project, userId, "TASK_COMMENT_UPDATED", "TASK_COMMENT", saved.getId().toString(), "UPDATE",
                Map.of("taskId", taskId.toString()));

        Map<UUID, String> names = taskApplicationService.resolveAssigneeDisplayNames(List.of(saved.getAuthorId()));
        return TaskCommentResponse.from(saved, names.get(saved.getAuthorId()), mentions);
    }

    @Transactional
    public void deleteComment(UUID organizationId, UUID taskId, UUID commentId, UUID userId) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to delete comments");
        }
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = taskApplicationService.resolveProject(organizationId, task.getProjectId(), userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        TaskComment comment = commentRepository.findById(commentId)
                .filter(c -> taskId.equals(c.getTaskId()) && project.getId().equals(c.getProjectId()))
                .orElseThrow(() -> new ResourceNotFoundException("Comment not found: id=" + commentId));

        if (!comment.getAuthorId().equals(userId) && !isOrgAdminOrOwner(project, userId)) {
            throw new AccessDeniedException("Only the comment author or an organization admin can delete this comment");
        }

        Instant now = Instant.now();
        comment.setDeletedAt(now);
        comment.setUpdatedAt(now);
        commentRepository.save(comment);
        recordAudit(project, userId, "TASK_COMMENT_DELETED", "TASK_COMMENT", comment.getId().toString(), "DELETE",
                Map.of("taskId", taskId.toString()));
    }

    @Transactional
    public TaskWatcherResponse addWatcher(
            UUID organizationId,
            UUID taskId,
            UUID actorUserId,
            AddWatcherCommand command) {
        if (actorUserId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to watch tasks");
        }
        Task task = taskApplicationService.getTaskById(organizationId, taskId, actorUserId);
        Project project = taskApplicationService.resolveProject(organizationId, task.getProjectId(), actorUserId);
        UUID targetUserId = (command != null && command.userId() != null) ? command.userId() : actorUserId;

        if (!targetUserId.equals(actorUserId)) {
            taskApplicationService.verifyProjectWriteAccess(project, actorUserId);
        }

        TaskWatcher watcher;
        if (watcherRepository.existsByTaskIdAndUserId(taskId, targetUserId)) {
            watcher = watcherRepository.findAllByTaskId(taskId).stream()
                    .filter(w -> w.getUserId().equals(targetUserId))
                    .findFirst()
                    .orElse(TaskWatcher.builder()
                            .taskId(taskId)
                            .userId(targetUserId)
                            .projectId(project.getId())
                            .workspaceId(project.getWorkspaceId())
                            .organizationId(project.getOrganizationId())
                            .createdAt(Instant.now())
                            .build());
        } else {
            watcher = watcherRepository.save(TaskWatcher.builder()
                    .taskId(taskId)
                    .userId(targetUserId)
                    .projectId(project.getId())
                    .workspaceId(project.getWorkspaceId())
                    .organizationId(project.getOrganizationId())
                    .createdAt(Instant.now())
                    .build());
        }

        Map<UUID, String> names = taskApplicationService.resolveAssigneeDisplayNames(List.of(targetUserId));
        return TaskWatcherResponse.from(watcher, names.get(targetUserId));
    }

    @Transactional
    public void removeSelfWatcher(UUID organizationId, UUID taskId, UUID userId) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to unwatch tasks");
        }
        taskApplicationService.getTaskById(organizationId, taskId, userId);
        watcherRepository.deleteByTaskIdAndUserId(taskId, userId);
    }

    @Transactional(readOnly = true)
    public List<TaskWatcherResponse> listWatchers(UUID organizationId, UUID taskId, UUID userId) {
        taskApplicationService.getTaskById(organizationId, taskId, userId);
        List<TaskWatcher> watchers = watcherRepository.findAllByTaskId(taskId);
        if (watchers.isEmpty()) {
            return List.of();
        }
        List<UUID> userIds = watchers.stream().map(TaskWatcher::getUserId).distinct().toList();
        Map<UUID, String> names = taskApplicationService.resolveAssigneeDisplayNames(userIds);
        return watchers.stream()
                .map(w -> TaskWatcherResponse.from(w, names.get(w.getUserId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TaskActivityLogResponse> listActivity(UUID organizationId, UUID taskId, UUID userId) {
        taskApplicationService.getTaskById(organizationId, taskId, userId);
        List<TaskActivityLog> entries = taskActivityService.findByTaskId(taskId);
        if (entries.isEmpty()) {
            return List.of();
        }
        List<UUID> actorIds = entries.stream().map(TaskActivityLog::getActorId).distinct().toList();
        Map<UUID, String> names = taskApplicationService.resolveAssigneeDisplayNames(actorIds);
        return entries.stream()
                .map(e -> TaskActivityLogResponse.from(e, names.get(e.getActorId())))
                .toList();
    }

    @Transactional
    public TaskAttachmentResponse uploadAttachment(
            UUID organizationId,
            UUID taskId,
            UUID userId,
            MultipartFile file) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to upload attachments");
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Attachment file must not be empty");
        }
        if (file.getSize() > MAX_ATTACHMENT_SIZE_BYTES) {
            throw new IllegalArgumentException("Attachment exceeds maximum allowed size of 10MB");
        }

        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = taskApplicationService.resolveProject(organizationId, task.getProjectId(), userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        String sanitizedFileName = sanitizeFileName(file.getOriginalFilename());
        String contentType = normalizeContentType(file.getContentType());
        validateFileSafety(sanitizedFileName, contentType);

        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read uploaded attachment", ex);
        }

        UUID storageToken = UUID.randomUUID();
        String storageKey = attachmentStoragePort.store(project.getId(), task.getId(), storageToken, sanitizedFileName, content);

        TaskAttachment attachment = TaskAttachment.builder()
                .taskId(task.getId())
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(project.getOrganizationId())
                .uploadedBy(userId)
                .fileName(sanitizedFileName)
                .contentType(contentType)
                .sizeBytes((long) content.length)
                .storageKey(storageKey)
                .createdAt(Instant.now())
                .build();

        TaskAttachment saved = attachmentRepository.save(attachment);
        taskActivityService.recordEntry(task, userId, "ATTACHMENT_ADDED", "attachment", null, sanitizedFileName);
        recordAudit(project, userId, "TASK_ATTACHMENT_UPLOADED", "TASK_ATTACHMENT", saved.getId().toString(), "CREATE",
                Map.of("taskId", taskId.toString(), "fileName", sanitizedFileName, "sizeBytes", saved.getSizeBytes()));

        Map<UUID, String> names = taskApplicationService.resolveAssigneeDisplayNames(List.of(userId));
        return TaskAttachmentResponse.from(saved, names.get(userId));
    }

    @Transactional(readOnly = true)
    public List<TaskAttachmentResponse> listAttachments(UUID organizationId, UUID taskId, UUID userId) {
        taskApplicationService.getTaskById(organizationId, taskId, userId);
        List<TaskAttachment> attachments = attachmentRepository.findAllByTaskId(taskId);
        if (attachments.isEmpty()) {
            return List.of();
        }
        List<UUID> uploaderIds = attachments.stream().map(TaskAttachment::getUploadedBy).distinct().toList();
        Map<UUID, String> names = taskApplicationService.resolveAssigneeDisplayNames(uploaderIds);
        return attachments.stream()
                .map(a -> TaskAttachmentResponse.from(a, names.get(a.getUploadedBy())))
                .toList();
    }

    @Transactional(readOnly = true)
    public DownloadedAttachment downloadAttachment(UUID organizationId, UUID taskId, UUID attachmentId, UUID userId) {
        Task task = taskApplicationService.getTaskById(organizationId, taskId, userId);
        TaskAttachment attachment = attachmentRepository.findById(attachmentId)
                .filter(a -> taskId.equals(a.getTaskId()) && task.getProjectId().equals(a.getProjectId()))
                .orElseThrow(() -> new ResourceNotFoundException("Attachment not found: id=" + attachmentId));
        byte[] content = attachmentStoragePort.load(attachment.getStorageKey());
        return new DownloadedAttachment(
                attachment.getFileName(),
                attachment.getContentType(),
                content.length,
                content
        );
    }

    @Transactional
    public void deleteAttachment(UUID organizationId, UUID taskId, UUID attachmentId, UUID userId) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to delete attachments");
        }
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = taskApplicationService.resolveProject(organizationId, task.getProjectId(), userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        TaskAttachment attachment = attachmentRepository.findById(attachmentId)
                .filter(a -> taskId.equals(a.getTaskId()) && project.getId().equals(a.getProjectId()))
                .orElseThrow(() -> new ResourceNotFoundException("Attachment not found: id=" + attachmentId));

        if (!attachment.getUploadedBy().equals(userId) && !isOrgAdminOrOwner(project, userId)) {
            throw new AccessDeniedException("Only the uploader or an organization admin can delete this attachment");
        }

        attachmentRepository.deleteById(attachment.getId());
        attachmentStoragePort.delete(attachment.getStorageKey());
        taskActivityService.recordEntry(task, userId, "ATTACHMENT_DELETED", "attachment", attachment.getFileName(), null);
        recordAudit(project, userId, "TASK_ATTACHMENT_DELETED", "TASK_ATTACHMENT", attachment.getId().toString(), "DELETE",
                Map.of("taskId", taskId.toString(), "fileName", attachment.getFileName()));
    }

    private boolean isOrgAdminOrOwner(Project project, UUID userId) {
        if (project.getOrganizationId() == null) {
            return true; // PERSONAL workspace owner already verified by verifyProjectWriteAccess
        }
        if (identityServiceClient == null) {
            return false;
        }
        RemoteOrganizationAssignmentContextDto ctx = identityServiceClient.getOrganizationAssignmentContext(
                project.getOrganizationId(), userId, null, project.getTeamId());
        if (ctx == null || ctx.actor() == null || ctx.actor().roleName() == null) {
            return false;
        }
        String role = ctx.actor().roleName().toUpperCase(Locale.ROOT);
        return "OWNER".equals(role) || "ADMIN".equals(role) || "ORG_ADMIN".equals(role);
    }

    private List<String> extractMentions(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        Matcher matcher = MENTION_PATTERN.matcher(body);
        Set<String> seen = new LinkedHashSet<>();
        while (matcher.find()) {
            seen.add(matcher.group(1).toLowerCase(Locale.ROOT));
        }
        return List.copyOf(seen);
    }

    private String serializeMentions(List<String> mentions) {
        if (mentions == null || mentions.isEmpty()) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(mentions);
        } catch (Exception ex) {
            return "[]";
        }
    }

    private List<String> deserializeMentions(String mentionsJson) {
        if (mentionsJson == null || mentionsJson.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(mentionsJson, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String sanitizeFileName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "attachment.bin";
        }
        String normalized = Paths.get(rawName.replace('\\', '/')).getFileName().toString();
        String cleaned = normalized.replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return "attachment.bin";
        }
        return cleaned.length() > 255 ? cleaned.substring(cleaned.length() - 255) : cleaned;
    }

    private String normalizeContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return "application/octet-stream";
        }
        return contentType.trim().toLowerCase(Locale.ROOT);
    }

    private void validateFileSafety(String fileName, String contentType) {
        int dotIdx = fileName.lastIndexOf('.');
        if (dotIdx >= 0 && dotIdx < fileName.length() - 1) {
            String ext = fileName.substring(dotIdx + 1).toLowerCase(Locale.ROOT);
            if (BLOCKED_EXTENSIONS.contains(ext)) {
                throw new IllegalArgumentException("Unsupported executable or script attachment type: ." + ext);
            }
        }
        if (BLOCKED_MIME_TYPES.contains(contentType)) {
            throw new IllegalArgumentException("Unsupported executable or script MIME type: " + contentType);
        }
    }

    private String abbreviate(String value, int maxLen) {
        if (value == null) return null;
        return value.length() <= maxLen ? value : value.substring(0, maxLen - 3) + "...";
    }

    private void recordAudit(
            Project project,
            UUID actorId,
            String eventType,
            String entityType,
            String entityId,
            String action,
            Map<String, Object> metadata) {
        if (auditService != null) {
            auditService.recordEvent(
                    project.getOrganizationId(),
                    project.getWorkspaceId(),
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
}
