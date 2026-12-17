package com.forgeai.identity.notification;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.identity.application.port.out.UserRepository;
import com.forgeai.identity.domain.event.EventEnvelope;
import com.forgeai.identity.domain.valueobject.Username;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Consumes cross-service ForgeAI domain events (via RabbitMQ and local Spring event bus),
 * persists in-app notifications, triggers live SSE + ChatOps alerts, and dispatches
 * HMAC-signed SSRF-checked outbound webhooks.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationDomainEventListener {

    private final NotificationHubService notificationHubService;
    private final OutboundWebhookService outboundWebhookService;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    @EventListener
    public void onLocalEnvelope(EventEnvelope<?> envelope) {
        if (envelope == null || envelope.getEventType() == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(envelope);
            handleRawJsonEvent(json);
        } catch (Exception e) {
            log.warn("Failed to process local domain event {}: {}", envelope.getEventType(), e.getMessage());
        }
    }

    public void handleRawJsonEvent(String json) {
        if (json == null || json.isBlank()) {
            return;
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            String eventType = root.path("eventType").asText("");
            JsonNode payload = root.has("payload") && !root.get("payload").isNull() ? root.get("payload") : root;

            UUID workspaceId = parseUuid(payload.path("workspaceId").asText(null));
            UUID organizationId = parseUuid(payload.path("organizationId").asText(null));
            Map<String, Object> payloadMap = objectMapper.convertValue(payload, new TypeReference<>() {});

            switch (eventType) {
                case "TASK_ASSIGNED", "TASK_CREATED", "TASK_UPDATED", "TASK_STATUS_CHANGED" -> {
                    UUID assigneeId = parseUuid(payload.path("assigneeId").asText(null));
                    String taskKey = payload.path("taskKey").asText("Task");
                    String titleText = payload.path("title").asText(taskKey);
                    String projectId = payload.path("projectId").asText("");
                    UUID taskId = parseUuid(payload.path("taskId").asText(null));
                    if (assigneeId != null && ("TASK_ASSIGNED".equals(eventType) || "TASK_CREATED".equals(eventType))) {
                        notificationHubService.notifyUser(
                                assigneeId,
                                workspaceId,
                                organizationId,
                                "TASK",
                                eventType,
                                "Task assigned: " + taskKey,
                                "You were assigned to " + titleText,
                                "TASK",
                                taskId != null ? taskId.toString() : taskKey,
                                !projectId.isBlank() ? "/projects/" + projectId : "/projects"
                        );
                    }
                    outboundWebhookService.dispatchEvent(workspaceId, organizationId, eventType, payloadMap);
                }
                case "TASK_COMMENTED" -> {
                    String taskKey = payload.path("taskKey").asText("Task");
                    String projectId = payload.path("projectId").asText("");
                    String taskId = payload.path("taskId").asText("");
                    UUID authorId = parseUuid(payload.path("authorId").asText(null));
                    JsonNode mentions = payload.path("mentions");
                    if (mentions.isArray()) {
                        for (JsonNode m : mentions) {
                            String username = m.asText("").replace("@", "").trim();
                            if (username.isEmpty()) continue;
                            try {
                                userRepository.findByUsername(new Username(username)).ifPresent(user -> {
                                    if (!user.getId().equals(authorId)) {
                                        notificationHubService.notifyUser(
                                                user.getId(),
                                                workspaceId,
                                                organizationId,
                                                "COMMENT",
                                                "TASK_COMMENTED",
                                                "Mentioned on " + taskKey,
                                                "You were mentioned in a comment on " + taskKey,
                                                "TASK",
                                                taskId,
                                                !projectId.isBlank() ? "/projects/" + projectId : "/projects"
                                        );
                                    }
                                });
                            } catch (IllegalArgumentException ignored) {
                            }
                        }
                    }
                    outboundWebhookService.dispatchEvent(workspaceId, organizationId, eventType, payloadMap);
                }
                case "QUALITY_GATE_EVALUATED" -> {
                    String status = payload.path("status").asText("PASSED");
                    String policyName = payload.path("policyName").asText("Quality Gate");
                    String testRunId = payload.path("testRunId").asText("");
                    for (UUID uid : notificationHubService.resolveOrgOrWorkspaceRecipients(workspaceId, organizationId)) {
                        notificationHubService.notifyUser(
                                uid,
                                workspaceId,
                                organizationId,
                                "QUALITY",
                                "QUALITY_GATE_EVALUATED",
                                "Quality Gate " + status + ": " + policyName,
                                "Test run evaluation finished with status " + status + ".",
                                "TEST_RUN",
                                testRunId,
                                "/test-runs"
                        );
                    }
                    outboundWebhookService.dispatchEvent(workspaceId, organizationId, eventType, payloadMap);
                }
                case "PULL_REQUEST_MERGED" -> {
                    int prNumber = payload.path("prNumber").asInt(payload.path("pullRequestNumber").asInt(0));
                    String repoName = payload.path("repositoryName").asText("repository");
                    String prTitle = payload.path("title").asText("PR #" + prNumber);
                    for (UUID uid : notificationHubService.resolveOrgOrWorkspaceRecipients(workspaceId, organizationId)) {
                        notificationHubService.notifyUser(
                                uid,
                                workspaceId,
                                organizationId,
                                "SCM",
                                "PULL_REQUEST_MERGED",
                                "PR #" + prNumber + " merged in " + repoName,
                                prTitle,
                                "PULL_REQUEST",
                                String.valueOf(prNumber),
                                "/repositories"
                        );
                    }
                    outboundWebhookService.dispatchEvent(workspaceId, organizationId, eventType, payloadMap);
                }
                case "PASSWORD_RESET_REQUESTED" -> {
                    UUID userId = parseUuid(payload.path("userId").asText(null));
                    if (userId != null) {
                        // Never place resetToken inside persistent notification body
                        notificationHubService.notifyUser(
                                userId,
                                null,
                                null,
                                "SECURITY",
                                "PASSWORD_RESET_REQUESTED",
                                "Password reset requested",
                                "A password reset request was initiated for your account. If this wasn't you, review active sessions immediately.",
                                "USER",
                                userId.toString(),
                                "/settings"
                        );
                    }
                }
                case "AI_RISK_ALERT", "HIGH_RISK_FINDING" -> {
                    String summary = payload.path("summary").asText("High severity risk detected during PR analysis.");
                    String entityId = payload.path("analysisId").asText(payload.path("repositoryId").asText(""));
                    for (UUID uid : notificationHubService.resolveOrgOrWorkspaceRecipients(workspaceId, organizationId)) {
                        notificationHubService.notifyUser(
                                uid,
                                workspaceId,
                                organizationId,
                                "SECURITY",
                                eventType,
                                "High-Severity AI Risk Alert",
                                summary,
                                "AI_ANALYSIS",
                                entityId,
                                "/code-intelligence"
                        );
                    }
                    outboundWebhookService.dispatchEvent(workspaceId, organizationId, eventType, payloadMap);
                }
                default -> {
                    // For any other workspace event, still honor explicit outbound webhook subscriptions
                    if (workspaceId != null || organizationId != null) {
                        outboundWebhookService.dispatchEvent(workspaceId, organizationId, eventType, payloadMap);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to route domain event for notifications: {}", e.getMessage());
        }
    }

    private UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank() || "null".equalsIgnoreCase(raw)) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
