package com.forgeai.testing.infrastructure.outbox;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.domain.event.DomainEvent;
import com.forgeai.testing.domain.event.EventEnvelope;
import com.forgeai.testing.domain.event.QualityGateEvaluatedEvent;
import com.forgeai.testing.domain.event.TestRunCompletedEvent;
import com.forgeai.testing.domain.event.TestRunFailedEvent;
import com.forgeai.testing.infrastructure.logging.StructuredLogger;
import com.forgeai.testing.infrastructure.messaging.EventPublisher;
import com.forgeai.testing.infrastructure.metrics.TestingMetrics;
import com.forgeai.testing.infrastructure.persistence.entity.OutboxEventEntity;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataOutboxEventRepository;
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

@Slf4j
@Component
public class OutboxPublisherRelay {

    private final SpringDataOutboxEventRepository outboxEventRepository;
    private final EventPublisher eventPublisher;
    private final ObjectMapper objectMapper;
    private final TestingMetrics testingMetrics;
    private final StructuredLogger structuredLogger;
    private final TransactionTemplate transactionTemplate;

    @Value("${forgeai.outbox.batch-size:50}")
    private int batchSize = 50;

    @Value("${forgeai.outbox.max-attempts:5}")
    private int maxAttempts = 5;

    public OutboxPublisherRelay(SpringDataOutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher) {
        this(outboxEventRepository, eventPublisher, null, null, null, null, null);
    }

    public OutboxPublisherRelay(SpringDataOutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher,
            TestingMetrics testingMetrics,
            StructuredLogger structuredLogger) {
        this(outboxEventRepository, eventPublisher, null, testingMetrics, structuredLogger, null, null);
    }

    @Autowired
    public OutboxPublisherRelay(SpringDataOutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher,
            @Autowired(required = false) ObjectMapper objectMapper,
            @Autowired(required = false) TestingMetrics testingMetrics,
            @Autowired(required = false) StructuredLogger structuredLogger,
            @Autowired(required = false) TransactionTemplate transactionTemplate,
            @Autowired(required = false) PlatformTransactionManager transactionManager) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventPublisher = eventPublisher;
        this.testingMetrics = testingMetrics;
        this.structuredLogger = structuredLogger;
        this.objectMapper = (objectMapper != null ? objectMapper.copy() : new ObjectMapper().findAndRegisterModules())
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        this.transactionTemplate = transactionTemplate != null
                ? transactionTemplate
                : (transactionManager != null ? new TransactionTemplate(transactionManager) : null);
    }

    @Scheduled(fixedDelayString = "${forgeai.outbox.poll-interval-ms:500}")
    public void pollAndPublish() {
        processOutboxBatch();
    }

    public int processOutboxBatch() {
        List<OutboxEventEntity> claimed = transactionTemplate != null
                ? transactionTemplate.execute(status -> claimPendingBatch())
                : claimPendingBatch();
        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }
        for (OutboxEventEntity entity : claimed) {
            publishSingleEntity(entity);
        }
        return claimed.size();
    }

    private List<OutboxEventEntity> claimPendingBatch() {
        List<OutboxEventEntity> pendingEvents;
        try {
            pendingEvents = outboxEventRepository.findUnpublishedEventsForProcessing(batchSize, maxAttempts);
        } catch (Exception e) {
            pendingEvents = outboxEventRepository.findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();
        }

        if (testingMetrics != null) {
            try {
                testingMetrics.updatePendingOutboxCount((int) outboxEventRepository.countByPublishedAtIsNull());
            } catch (Exception ignored) {
                testingMetrics.updatePendingOutboxCount(pendingEvents.size());
            }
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
        return pendingEvents;
    }

    private void saveEntityState(OutboxEventEntity entity) {
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status -> outboxEventRepository.save(entity));
        } else {
            outboxEventRepository.save(entity);
        }
    }

    private void publishSingleEntity(OutboxEventEntity entity) {
        String traceId = entity.getTraceId();
        String correlationId = entity.getCorrelationId();
        if (traceId != null && !traceId.isBlank()) {
            MDC.put("traceId", traceId);
        }
        if (correlationId != null && !correlationId.isBlank()) {
            MDC.put("correlationId", correlationId);
        }

        long start = System.currentTimeMillis();

        try {
            dispatchEntity(entity);

            long latency = System.currentTimeMillis() - start;
            entity.setPublishedAt(Instant.now());
            entity.setStatus("PUBLISHED");
            entity.setNextRetryAt(null);
            entity.setLastError(null);
            saveEntityState(entity);

            if (testingMetrics != null) {
                testingMetrics.recordOutboxSuccess(latency);
            }

            if (structuredLogger != null) {
                structuredLogger.logEvent("INFO", "outbox.event.published", "publish", "SUCCESS", latency, null,
                        "Published testing outbox event " + entity.getId(),
                        Map.of(
                                "eventId", entity.getId().toString(),
                                "eventType", entity.getEventType(),
                                "aggregateType", entity.getAggregateType(),
                                "aggregateId", entity.getAggregateId()));
            }
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - start;
            int attempts = (entity.getAttemptCount() != null ? entity.getAttemptCount() : 0) + 1;
            entity.setAttemptCount(attempts);
            entity.setLastError(e.getMessage());

            int configuredMax = entity.getMaxAttempts() != null && entity.getMaxAttempts() > 0
                    ? entity.getMaxAttempts()
                    : maxAttempts;

            if (attempts >= configuredMax) {
                entity.setStatus("DEAD_LETTER");
                entity.setDeadLetterAt(Instant.now());
                entity.setNextRetryAt(null);

                if (testingMetrics != null) {
                    testingMetrics.recordOutboxDeadLetter();
                }

                if (structuredLogger != null) {
                    java.util.Map<String, Object> deadMeta = new java.util.HashMap<>();
                    deadMeta.put("eventId", entity.getId() != null ? entity.getId().toString() : null);
                    deadMeta.put("eventType", entity.getEventType());
                    deadMeta.put("attempts", attempts);
                    deadMeta.put("maxAttempts", configuredMax);
                    structuredLogger.logEvent("ERROR", "outbox.event.dead_letter", "publish", "DEAD_LETTER", latency,
                            e.getClass().getSimpleName(),
                            "Testing outbox event " + entity.getId() + " moved to dead letter after " + attempts
                                    + " attempts: " + e.getMessage(),
                            deadMeta);
                }
            } else {
                entity.setStatus("RETRYING");
                long backoffSeconds = (long) Math.min(300, Math.pow(2, attempts));
                entity.setNextRetryAt(Instant.now().plusSeconds(backoffSeconds));

                if (testingMetrics != null) {
                    testingMetrics.recordOutboxRetry();
                }

                if (structuredLogger != null) {
                    java.util.Map<String, Object> retryMeta = new java.util.HashMap<>();
                    retryMeta.put("eventId", entity.getId() != null ? entity.getId().toString() : null);
                    retryMeta.put("eventType", entity.getEventType());
                    retryMeta.put("attempts", attempts);
                    retryMeta.put("nextRetryInSeconds", backoffSeconds);
                    structuredLogger.logEvent("WARN", "outbox.event.retry", "publish", "RETRYING", latency,
                            e.getClass().getSimpleName(),
                            "Testing outbox event " + entity.getId() + " failed attempt " + attempts + "; retrying in "
                                    + backoffSeconds + "s: " + e.getMessage(),
                            retryMeta);
                }
            }

            saveEntityState(entity);
        } finally {
            if (traceId != null && !traceId.isBlank()) {
                MDC.remove("traceId");
            }
            if (correlationId != null && !correlationId.isBlank()) {
                MDC.remove("correlationId");
            }
        }
    }

    private void dispatchEntity(OutboxEventEntity entity) throws Exception {
        JsonNode rootNode = objectMapper.readTree(entity.getPayload());
        while (rootNode != null && rootNode.isTextual()) {
            rootNode = objectMapper.readTree(rootNode.asText());
        }
        String eventType = entity.getEventType();
        JsonNode payloadNode = rootNode != null && rootNode.has("payload") ? rootNode.get("payload") : rootNode;

        DomainEvent domainEvent = switch (eventType) {
            case "TEST_RUN_COMPLETED" -> objectMapper.treeToValue(payloadNode, TestRunCompletedEvent.class);
            case "TEST_RUN_FAILED" -> objectMapper.treeToValue(payloadNode, TestRunFailedEvent.class);
            case "QUALITY_GATE_EVALUATED" -> objectMapper.treeToValue(payloadNode, QualityGateEvaluatedEvent.class);
            default -> null;
        };

        if (domainEvent == null) {
            throw new IllegalArgumentException("Unsupported or unmapped outbox event type: " + eventType);
        }
        EventEnvelope<DomainEvent> envelope = EventEnvelope.from(domainEvent, entity.getTraceId());
        eventPublisher.publish(envelope);
    }
}
