package com.forgeai.project.infrastructure.messaging;

import com.forgeai.project.application.service.GitTaskReferenceMatcher;
import com.forgeai.project.domain.event.BranchCreatedEvent;
import com.forgeai.project.domain.event.CodeLinkedEvent;
import com.forgeai.project.domain.event.CommitCreatedEvent;
import com.forgeai.project.domain.event.EventEnvelope;
import com.forgeai.project.domain.event.PullRequestOpenedEvent;
import com.forgeai.project.domain.event.TaskStatusChangedEvent;
import com.forgeai.project.domain.model.CodeLink;
import com.forgeai.project.domain.model.CodeLinkType;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.repository.CodeLinkRepository;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.infrastructure.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class SourceControlEventConsumer {

    private final TaskRepository taskRepository;
    private final CodeLinkRepository codeLinkRepository;
    private final OutboxService outboxService;

    @EventListener
    @Transactional
    public void handleApplicationEvent(EventEnvelope<?> envelope) {
        if (envelope == null || envelope.getPayload() == null) {
            return;
        }

        // Restore incoming traceId into MDC for continued correlation
        String traceId = envelope.getTraceId();
        if (traceId != null && !traceId.isBlank()) {
            MDC.put("traceId", traceId);
        }

        try {
            Object payload = envelope.getPayload();
            if (payload instanceof CommitCreatedEvent commitEvent) {
                onCommitCreated(commitEvent);
            } else if (payload instanceof PullRequestOpenedEvent prEvent) {
                onPullRequestOpened(prEvent);
            } else if (payload instanceof BranchCreatedEvent branchEvent) {
                onBranchCreated(branchEvent);
            } else if ("PULL_REQUEST_MERGED".equalsIgnoreCase(envelope.getEventType())
                    && payload instanceof java.util.Map<?, ?> mapPayload) {
                @SuppressWarnings("unchecked")
                java.util.Map<String, Object> typedMap = (java.util.Map<String, Object>) mapPayload;
                onPullRequestMerged(typedMap);
            }
        } finally {
            if (traceId != null) {
                MDC.remove("traceId");
            }
        }
    }

    @EventListener
    @Transactional
    public void onCommitCreated(CommitCreatedEvent event) {
        if (event == null || event.getMessage() == null) {
            return;
        }

        Set<String> matchedTaskKeys = extractTaskKeys(event.getMessage());

        for (String taskKey : matchedTaskKeys) {
            Optional<Task> taskOpt = resolveTask(event.getOrganizationId(), event.getWorkspaceId(), taskKey);
            if (taskOpt.isPresent()) {
                Task task = taskOpt.get();
                linkArtifact(task, CodeLinkType.COMMIT, event.getSha(), event.getRepositoryId(),
                        "GIT_COMMIT_AUTO_LINK");

                boolean hasScopedCompletion = GitTaskReferenceMatcher.isTaskCompletedInText(event.getMessage(),
                        taskKey);
                TaskStatus targetStatus = null;
                if (hasScopedCompletion && task.getStatus() != TaskStatus.DONE) {
                    targetStatus = TaskStatus.DONE;
                } else if (task.getStatus() == TaskStatus.TODO) {
                    targetStatus = TaskStatus.IN_PROGRESS;
                }
                transitionTaskStatus(task, targetStatus);
            } else {
                log.debug("No matching task found for key {} in org {} ws {}", taskKey, event.getOrganizationId(),
                        event.getWorkspaceId());
            }
        }
    }

    @EventListener
    @Transactional
    public void onPullRequestOpened(PullRequestOpenedEvent event) {
        if (event == null) {
            return;
        }

        String titleAndBody = (event.getTitle() != null ? event.getTitle() : "") + " " +
                (event.getBody() != null ? event.getBody() : "");
        String combinedText = titleAndBody + " " +
                (event.getSourceBranch() != null ? event.getSourceBranch() : "");

        Set<String> matchedTaskKeys = extractTaskKeys(combinedText);
        String externalRef = "PR-#" + event.getNumber();

        for (String taskKey : matchedTaskKeys) {
            Optional<Task> taskOpt = resolveTask(event.getOrganizationId(), event.getWorkspaceId(), taskKey);
            if (taskOpt.isPresent()) {
                Task task = taskOpt.get();
                linkArtifact(task, CodeLinkType.PULL_REQUEST, externalRef, event.getRepositoryId(), "GIT_PR_AUTO_LINK");

                boolean hasScopedCompletion = GitTaskReferenceMatcher.isTaskCompletedInText(titleAndBody, taskKey);
                TaskStatus targetStatus = null;
                if (hasScopedCompletion && task.getStatus() != TaskStatus.DONE) {
                    targetStatus = TaskStatus.DONE;
                } else if (task.getStatus() == TaskStatus.TODO ||
                        task.getStatus() == TaskStatus.IN_PROGRESS) {
                    targetStatus = TaskStatus.IN_REVIEW;
                }
                transitionTaskStatus(task, targetStatus);
            } else {
                log.debug("No matching task found for key {} in org {} ws {}", taskKey, event.getOrganizationId(),
                        event.getWorkspaceId());
            }
        }
    }

    @Transactional
    public void onPullRequestMerged(java.util.Map<String, Object> eventPayload) {
        if (eventPayload == null || eventPayload.isEmpty()) {
            return;
        }

        String title = eventPayload.get("title") != null ? String.valueOf(eventPayload.get("title")) : "";
        String sourceBranch = eventPayload.get("sourceBranch") != null
                ? String.valueOf(eventPayload.get("sourceBranch"))
                : "";
        String body = eventPayload.get("body") != null ? String.valueOf(eventPayload.get("body")) : "";
        String combinedText = title + " " + sourceBranch + " " + body;

        UUID organizationId = parseUuid(eventPayload.get("organizationId"));
        UUID workspaceId = parseUuid(eventPayload.get("workspaceId"));
        UUID repositoryId = parseUuid(eventPayload.get("repositoryId"));
        UUID effectiveWsId = workspaceId != null ? workspaceId : organizationId;

        Set<String> matchedTaskKeys = extractTaskKeys(combinedText);
        for (String taskKey : matchedTaskKeys) {
            Optional<Task> taskOpt = resolveTask(organizationId, workspaceId, taskKey);
            if (taskOpt.isPresent()) {
                Task task = taskOpt.get();
                if (task.getStatus() != com.forgeai.project.domain.model.TaskStatus.DONE) {
                    task.setStatus(com.forgeai.project.domain.model.TaskStatus.DONE);
                    task.setUpdatedAt(Instant.now());
                    taskRepository.save(task);
                    log.info("Auto-progressed task {} to DONE on PR merge", taskKey);
                }
            }
        }

        Object prNumber = eventPayload.get("number");
        if (prNumber != null) {
            String externalRef = "PR-#" + prNumber;
            List<CodeLink> links = codeLinkRepository.findAllByLinkTypeAndExternalRef(CodeLinkType.PULL_REQUEST,
                    externalRef);
            for (CodeLink link : links) {
                if (repositoryId != null && link.getRepositoryId() != null
                        && !repositoryId.equals(link.getRepositoryId())) {
                    continue;
                }
                if (effectiveWsId != null && link.getWorkspaceId() != null
                        && !effectiveWsId.equals(link.getWorkspaceId())) {
                    continue;
                }
                if (organizationId != null && link.getOrganizationId() != null
                        && !organizationId.equals(link.getOrganizationId())) {
                    continue;
                }
                taskRepository.findById(link.getTaskId()).ifPresent(task -> {
                    if (task.getStatus() != com.forgeai.project.domain.model.TaskStatus.DONE) {
                        task.setStatus(com.forgeai.project.domain.model.TaskStatus.DONE);
                        task.setUpdatedAt(Instant.now());
                        taskRepository.save(task);
                        log.info("Auto-progressed task {} ({}) to DONE via linked PR {}", task.getTaskKey(),
                                task.getId(), externalRef);
                    }
                });
            }
        }
    }

    private UUID parseUuid(Object raw) {
        if (raw == null)
            return null;
        try {
            return UUID.fromString(String.valueOf(raw));
        } catch (Exception e) {
            return null;
        }
    }

    @EventListener
    @Transactional
    public void onBranchCreated(BranchCreatedEvent event) {
        if (event == null || event.getBranchName() == null) {
            return;
        }

        Set<String> matchedTaskKeys = extractTaskKeys(event.getBranchName());
        for (String taskKey : matchedTaskKeys) {
            Optional<Task> taskOpt = resolveTask(event.getOrganizationId(), event.getWorkspaceId(), taskKey);
            if (taskOpt.isPresent()) {
                Task task = taskOpt.get();
                linkArtifact(task, CodeLinkType.BRANCH, event.getBranchName(), event.getRepositoryId(),
                        "GIT_BRANCH_AUTO_LINK");
                if (task.getStatus() == TaskStatus.TODO) {
                    transitionTaskStatus(task, TaskStatus.IN_PROGRESS);
                }
            } else {
                log.debug("No matching task found for key {} in org {} ws {}", taskKey, event.getOrganizationId(),
                        event.getWorkspaceId());
            }
        }
    }

    private Optional<Task> resolveTask(UUID organizationId, UUID workspaceId, String rawTaskKey) {
        if (rawTaskKey == null || rawTaskKey.isBlank()) {
            return Optional.empty();
        }
        String key = rawTaskKey.trim().toUpperCase();

        if (organizationId != null) {
            Optional<Task> orgOpt = taskRepository.findByOrganizationIdAndTaskKeyIgnoreCase(organizationId, key);
            if (orgOpt.isPresent()) {
                return orgOpt;
            }
            orgOpt = taskRepository.findByOrganizationIdAndTaskKey(organizationId, key);
            if (orgOpt.isPresent()) {
                return orgOpt;
            }
        }

        if (workspaceId != null) {
            Optional<Task> wsOpt = taskRepository.findByWorkspaceIdAndTaskKeyIgnoreCase(workspaceId, key);
            if (wsOpt.isPresent()) {
                return wsOpt;
            }
        }

        if (organizationId == null) {
            return taskRepository.findAllByTaskKeyIgnoreCase(key).stream()
                    .filter(t -> t.getOrganizationId() == null
                            && (workspaceId == null || workspaceId.equals(t.getWorkspaceId())))
                    .findFirst();
        }

        return Optional.empty();
    }

    private void transitionTaskStatus(Task task, TaskStatus targetStatus) {
        if (task == null || targetStatus == null || task.getStatus() == targetStatus) {
            return;
        }
        TaskStatus previousStatus = task.getStatus();
        if (!previousStatus.canTransitionTo(targetStatus)) {
            return;
        }
        Instant now = Instant.now();
        task.setStatus(targetStatus);
        task.setUpdatedAt(now);
        taskRepository.save(task);
        String currentTraceId = MDC.get("traceId");
        outboxService.publish(TaskStatusChangedEvent.builder()
                .taskId(task.getId())
                .projectId(task.getProjectId())
                .workspaceId(task.getWorkspaceId())
                .organizationId(task.getOrganizationId() != null ? task.getOrganizationId()
                        : UUID.fromString("00000000-0000-0000-0000-000000000000"))
                .taskKey(task.getTaskKey())
                .oldStatus(previousStatus)
                .newStatus(targetStatus)
                .timestamp(now)
                .build(), currentTraceId != null ? currentTraceId : ("trace-task-status-" + task.getId()));
        log.info("Auto-progressed task {} from {} to {}", task.getTaskKey(), previousStatus, targetStatus);
    }

    private void linkArtifact(Task task, CodeLinkType linkType, String externalRef, java.util.UUID repositoryId,
            String createdBy) {
        boolean alreadyExists = repositoryId != null
                ? codeLinkRepository.existsByTaskIdAndLinkTypeAndExternalRefAndRepositoryId(
                        task.getId(), linkType, externalRef, repositoryId)
                : codeLinkRepository.existsByTaskIdAndLinkTypeAndExternalRef(task.getId(), linkType, externalRef);
        if (alreadyExists) {
            log.debug("Code link already exists: task={}, type={}, ref={}, repo={}", task.getId(), linkType,
                    externalRef, repositoryId);
            return;
        }

        Instant now = Instant.now();
        CodeLink codeLink = CodeLink.builder()
                .organizationId(task.getOrganizationId())
                .workspaceId(task.getWorkspaceId() != null ? task.getWorkspaceId() : task.getOrganizationId())
                .taskId(task.getId())
                .linkType(linkType)
                .externalRef(externalRef)
                .repositoryId(repositoryId)
                .createdBy(createdBy)
                .createdAt(now)
                .build();

        CodeLink saved = codeLinkRepository.save(codeLink);

        CodeLinkedEvent event = CodeLinkedEvent.builder()
                .codeLinkId(saved.getId())
                .organizationId(task.getOrganizationId())
                .taskId(task.getId())
                .linkType(saved.getLinkType())
                .externalRef(saved.getExternalRef())
                .repositoryId(saved.getRepositoryId())
                .timestamp(now)
                .build();

        String currentTraceId = MDC.get("traceId");
        outboxService.publish(event, currentTraceId != null ? currentTraceId : ("trace-link-" + saved.getId()));

        log.info("Auto-linked code artifact [traceId={}]: taskKey={}, type={}, ref={}",
                currentTraceId, task.getTaskKey(), linkType, externalRef);
    }

    private Set<String> extractTaskKeys(String text) {
        return GitTaskReferenceMatcher.extractTaskKeys(text);
    }
}
