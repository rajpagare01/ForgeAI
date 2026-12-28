package com.forgeai.project.infrastructure.outbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.domain.event.BranchCreatedEvent;
import com.forgeai.project.domain.event.CodeLinkedEvent;
import com.forgeai.project.domain.event.CommitCreatedEvent;
import com.forgeai.project.domain.event.DomainEvent;
import com.forgeai.project.domain.event.EventEnvelope;
import com.forgeai.project.domain.event.ProjectCreatedEvent;
import com.forgeai.project.domain.event.PullRequestOpenedEvent;
import com.forgeai.project.domain.event.TaskCreatedEvent;
import com.forgeai.project.domain.event.TaskStatusChangedEvent;
import com.forgeai.project.domain.event.UserCreatedEvent;
import com.forgeai.project.domain.event.UserUpdatedEvent;
import com.forgeai.project.infrastructure.logging.StructuredLogger;
import com.forgeai.project.infrastructure.metrics.ProjectMetrics;
import com.forgeai.project.infrastructure.persistence.entity.OutboxEventEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataOutboxEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
public class OutboxPublisherRelay {

    private final SpringDataOutboxEventRepository outboxEventRepository;
    private final EventPublisher eventPublisher;
    private final ObjectMapper objectMapper;
    private final ProjectMetrics projectMetrics;
    private final StructuredLogger structuredLogger;
    private final TransactionTemplate transactionTemplate;

    @Value("${outbox.publisher.batch-size:50}")
    private int batchSize = 50;

    @Value("${outbox.publisher.max-attempts:5}")
    private int maxAttempts = 5;

    public OutboxPublisherRelay(SpringDataOutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher,
            ObjectMapper objectMapper) {
        this(outboxEventRepository, eventPublisher, objectMapper, null, null, null, null);
    }

    public OutboxPublisherRelay(SpringDataOutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher,
            ObjectMapper objectMapper,
            ProjectMetrics projectMetrics,
            StructuredLogger structuredLogger) {
        this(outboxEventRepository, eventPublisher, objectMapper, projectMetrics, structuredLogger, null, null);
    }

    @Autowired
    public OutboxPublisherRelay(SpringDataOutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher,
            ObjectMapper objectMapper,
            @Autowired(required = false) ProjectMetrics projectMetrics,
            @Autowired(required = false) StructuredLogger structuredLogger,
            @Autowired(required = false) TransactionTemplate transactionTemplate,
            @Autowired(required = false) PlatformTransactionManager transactionManager) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
        this.projectMetrics = projectMetrics;
        this.structuredLogger = structuredLogger;
        this.transactionTemplate = transactionTemplate != null
                ? transactionTemplate
                : (transactionManager != null ? new TransactionTemplate(transactionManager) : null);
    }

    @Scheduled(fixedDelayString = "${outbox.poll.interval-ms:500}")
    public void pollAndPublish() {
        processBatchInternal();
    }

    public int processBatchInternal() {
        List<OutboxEventEntity> claimed = transactionTemplate != null
                ? transactionTemplate.execute(status -> claimPendingBatch())
                : claimPendingBatch();
        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }
        for (OutboxEventEntity eventEntity : claimed) {
            publishSingleEvent(eventEntity);
        }
        return claimed.size();
    }

    private List<OutboxEventEntity> claimPendingBatch() {
        List<OutboxEventEntity> pendingEvents;
        try {
            pendingEvents = outboxEventRepository.findUnprocessedEventsForUpdate(batchSize, maxAttempts);
        } catch (Exception e) {
            Instant now = Instant.now();
            pendingEvents = outboxEventRepository.findTop100ByPublishedAtIsNullOrderByCreatedAtAsc().stream()
                    .filter(ev -> !"DEAD_LETTER".equalsIgnoreCase(ev.getStatus()))
                    .filter(ev -> ev.getNextRetryAt() == null || !ev.getNextRetryAt().isAfter(now))
                    .limit(batchSize)
                    .toList();
        }

        if (projectMetrics != null) {
            projectMetrics.updatePendingOutboxCount(pendingEvents.size());
        }

        if (pendingEvents.isEmpty()) {
            return pendingEvents;
        }

        Instant claimUntil = Instant.now().plusSeconds(60);
        for (OutboxEventEntity entity : pendingEvents) {
            entity.setStatus("RETRYING");
            entity.setNextRetryAt(claimUntil);
        }
        outboxEventRepository.saveAll(pendingEvents);
        log.debug("Outbox worker claimed {} events for off-lock publishing", pendingEvents.size());
        return pendingEvents;
    }

    private void saveEntityState(OutboxEventEntity eventEntity) {
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status -> outboxEventRepository.save(eventEntity));
        } else {
            outboxEventRepository.save(eventEntity);
        }
    }

    private void publishSingleEvent(OutboxEventEntity eventEntity) {
        String traceId = eventEntity.getTraceId();
        String correlationId = eventEntity.getCorrelationId();
        if (traceId != null && !traceId.isBlank()) {
            MDC.put("traceId", traceId);
        }
        if (correlationId != null && !correlationId.isBlank()) {
            MDC.put("correlationId", correlationId);
        }
        long start = System.currentTimeMillis();

        try {
            JsonNode rootNode = objectMapper.readTree(eventEntity.getPayload());
            while (rootNode != null && rootNode.isTextual()) {
                rootNode = objectMapper.readTree(rootNode.asText());
            }
            String eventType = eventEntity.getEventType();
            JsonNode payloadNode = rootNode != null && rootNode.has("payload") ? rootNode.get("payload") : rootNode;

            DomainEvent domainEvent = switch (eventType) {
                case "PROJECT_CREATED" -> objectMapper.treeToValue(payloadNode, ProjectCreatedEvent.class);
                case "TASK_CREATED" -> objectMapper.treeToValue(payloadNode, TaskCreatedEvent.class);
                case "TASK_STATUS_CHANGED" -> objectMapper.treeToValue(payloadNode, TaskStatusChangedEvent.class);
                case "CODE_LINKED" -> objectMapper.treeToValue(payloadNode, CodeLinkedEvent.class);
                case "COMMIT_CREATED" -> objectMapper.treeToValue(payloadNode, CommitCreatedEvent.class);
                case "BRANCH_CREATED" -> objectMapper.treeToValue(payloadNode, BranchCreatedEvent.class);
                case "PULL_REQUEST_OPENED" -> objectMapper.treeToValue(payloadNode, PullRequestOpenedEvent.class);
                case "USER_CREATED" -> objectMapper.treeToValue(payloadNode, UserCreatedEvent.class);
                case "USER_UPDATED" -> objectMapper.treeToValue(payloadNode, UserUpdatedEvent.class);
                default -> null;
            };

            EventEnvelope<?> envelope;
            if (domainEvent != null) {
                UUID eventId = (rootNode != null && rootNode.has("eventId") && !rootNode.get("eventId").isNull())
                        ? UUID.fromString(rootNode.get("eventId").asText())
                        : eventEntity.getId();
                envelope = EventEnvelope.builder()
                        .eventId(eventId != null ? eventId : UUID.randomUUID())
                        .eventType(domainEvent.getEventType())
                        .aggregateType(domainEvent.getAggregateType())
                        .aggregateId(domainEvent.getAggregateId())
                        .timestamp(domainEvent.getTimestamp() != null ? domainEvent.getTimestamp() : Instant.now())
                        .traceId(eventEntity.getTraceId())
                        .payload(domainEvent)
                        .build();
            } else {
                envelope = rootNode != null
                        ? objectMapper.treeToValue(rootNode, EventEnvelope.class)
                        : objectMapper.readValue(eventEntity.getPayload(), EventEnvelope.class);
            }

            eventPublisher.publish(envelope);

            long latency = System.currentTimeMillis() - start;
            eventEntity.setPublishedAt(Instant.now());
            eventEntity.setStatus("PUBLISHED");
            eventEntity.setNextRetryAt(null);
            eventEntity.setLastError(null);
            saveEntityState(eventEntity);

            if (projectMetrics != null) {
                projectMetrics.recordOutboxSuccess(latency);
            }
            if (structuredLogger != null) {
                Map<String, Object> logMeta = new java.util.HashMap<>();
                logMeta.put("eventId", eventEntity.getId() != null ? eventEntity.getId().toString() : "unknown");
                logMeta.put("eventType", eventEntity.getEventType() != null ? eventEntity.getEventType() : "UNKNOWN");
                structuredLogger.logEvent("INFO", "outbox.event.published", "publishSingleEvent", "SUCCESS",
                        latency, null, "Published outbox event id=" + eventEntity.getId(), logMeta);
            }

            log.debug("Successfully published outbox event: id={}, type={}",
                    eventEntity.getId(), eventEntity.getEventType());
        } catch (Exception ex) {
            long latency = System.currentTimeMillis() - start;
            int currentAttempts = eventEntity.getAttemptCount() + 1;
            int effectiveMax = eventEntity.getMaxAttempts() > 0 ? eventEntity.getMaxAttempts() : maxAttempts;
            eventEntity.setAttemptCount(currentAttempts);
            eventEntity.setLastError(ex.getMessage());

            if (currentAttempts >= effectiveMax) {
                eventEntity.setStatus("DEAD_LETTER");
                eventEntity.setDeadLetterAt(Instant.now());
                eventEntity.setNextRetryAt(null);
                saveEntityState(eventEntity);

                log.error(
                        "HIGH SEVERITY ALERT: Outbox event reached max retry attempts ({}/{}). Transitioned to DEAD_LETTER: id={}, type={}, error={}",
                        currentAttempts, effectiveMax, eventEntity.getId(), eventEntity.getEventType(), ex.getMessage());

                if (projectMetrics != null) {
                    projectMetrics.recordOutboxDeadLetter();
                }
                if (structuredLogger != null) {
                    Map<String, Object> deadMeta = new java.util.HashMap<>();
                    deadMeta.put("eventId", eventEntity.getId() != null ? eventEntity.getId().toString() : null);
                    deadMeta.put("eventType", eventEntity.getEventType());
                    deadMeta.put("attempts", currentAttempts);
                    deadMeta.put("maxAttempts", effectiveMax);
                    structuredLogger.logEvent("ERROR", "outbox.event.dead_letter", "publishSingleEvent", "DEAD_LETTER",
                            latency, ex.getClass().getSimpleName(),
                            "Outbox event moved to dead-letter: " + ex.getMessage(),
                            deadMeta);
                }
            } else {
                eventEntity.setStatus("RETRYING");
                long backoffSeconds = (long) Math.min(300, Math.pow(2, currentAttempts));
                eventEntity.setNextRetryAt(Instant.now().plusSeconds(backoffSeconds));
                saveEntityState(eventEntity);

                log.warn(
                        "Failed to dispatch outbox event (attempt {}/{}). Will retry with backoff: id={}, type={}, error={}",
                        currentAttempts, effectiveMax, eventEntity.getId(), eventEntity.getEventType(), ex.getMessage());

                if (projectMetrics != null) {
                    projectMetrics.recordOutboxRetry();
                }
                if (structuredLogger != null) {
                    Map<String, Object> retryMeta = new java.util.HashMap<>();
                    retryMeta.put("eventId", eventEntity.getId() != null ? eventEntity.getId().toString() : null);
                    retryMeta.put("eventType", eventEntity.getEventType());
                    retryMeta.put("attempts", currentAttempts);
                    retryMeta.put("nextRetrySeconds", backoffSeconds);
                    structuredLogger.logEvent("WARN", "outbox.event.retry", "publishSingleEvent", "RETRYING",
                            latency, ex.getClass().getSimpleName(),
                            "Outbox event scheduled for retry: " + ex.getMessage(),
                            retryMeta);
                }
            }
        } finally {
            MDC.remove("traceId");
            MDC.remove("correlationId");
        }
    }
}
