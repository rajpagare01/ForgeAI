package com.forgeai.identity.infrastructure.outbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.identity.domain.event.DomainEvent;
import com.forgeai.identity.domain.event.EmailVerificationRequestedEvent;
import com.forgeai.identity.domain.event.EventEnvelope;
import com.forgeai.identity.domain.event.MemberRoleChangedEvent;
import com.forgeai.identity.domain.event.OrganizationCreatedEvent;
import com.forgeai.identity.domain.event.UserCreatedEvent;
import com.forgeai.identity.domain.event.UserUpdatedEvent;
import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.OutboxEventEntity;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.OutboxEventRepository;
import com.forgeai.identity.infrastructure.logging.StructuredLogger;
import com.forgeai.identity.infrastructure.metrics.IdentityMetrics;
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

    private final OutboxEventRepository outboxEventRepository;
    private final EventPublisher eventPublisher;
    private final ObjectMapper objectMapper;
    private final IdentityMetrics identityMetrics;
    private final StructuredLogger structuredLogger;
    private final TransactionTemplate transactionTemplate;

    @Value("${outbox.publisher.batch-size:50}")
    private int batchSize = 50;

    @Value("${outbox.publisher.max-attempts:5}")
    private int maxAttempts = 5;

    public OutboxPublisherRelay(OutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher,
            ObjectMapper objectMapper) {
        this(outboxEventRepository, eventPublisher, objectMapper, null, null, null, null);
    }

    public OutboxPublisherRelay(OutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher,
            ObjectMapper objectMapper,
            IdentityMetrics identityMetrics,
            StructuredLogger structuredLogger) {
        this(outboxEventRepository, eventPublisher, objectMapper, identityMetrics, structuredLogger, null, null);
    }

    @Autowired
    public OutboxPublisherRelay(OutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher,
            ObjectMapper objectMapper,
            @Autowired(required = false) IdentityMetrics identityMetrics,
            @Autowired(required = false) StructuredLogger structuredLogger,
            @Autowired(required = false) TransactionTemplate transactionTemplate,
            @Autowired(required = false) PlatformTransactionManager transactionManager) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventPublisher = eventPublisher;
        this.objectMapper = (objectMapper != null ? objectMapper.copy() : new ObjectMapper().findAndRegisterModules())
                .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        this.identityMetrics = identityMetrics;
        this.structuredLogger = structuredLogger;
        this.transactionTemplate = transactionTemplate != null
                ? transactionTemplate
                : (transactionManager != null ? new TransactionTemplate(transactionManager) : null);
    }

    @Scheduled(fixedDelayString = "${outbox.poll.interval-ms:500}")
    public void processOutboxBatch() {
        try {
            processBatchInternal();
        } catch (Exception e) {
            log.error("Unhandled error during outbox batch processing loop", e);
        }
    }

    public int processBatchInternal() {
        List<OutboxEventEntity> claimed = transactionTemplate != null
                ? transactionTemplate.execute(status -> claimPendingBatch())
                : claimPendingBatch();
        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }
        for (OutboxEventEntity eventEntity : claimed) {
            processSingleEvent(eventEntity);
        }
        return claimed.size();
    }

    private List<OutboxEventEntity> claimPendingBatch() {
        List<OutboxEventEntity> pendingEvents = outboxEventRepository
                .findUnprocessedEventsForUpdateSkipLocked(batchSize, maxAttempts);

        if (identityMetrics != null) {
            try {
                identityMetrics.updatePendingOutboxCount((int) outboxEventRepository.countByPublishedAtIsNull());
            } catch (Exception ignored) {
                identityMetrics.updatePendingOutboxCount(pendingEvents.size());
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
        log.debug("Claimed {} identity outbox events for off-lock dispatch", pendingEvents.size());
        return pendingEvents;
    }

    private void saveEntityState(OutboxEventEntity entity) {
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status -> outboxEventRepository.save(entity));
        } else {
            outboxEventRepository.save(entity);
        }
    }

    private void processSingleEvent(OutboxEventEntity entity) {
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
            JsonNode rootNode = objectMapper.readTree(entity.getPayload());
            while (rootNode != null && rootNode.isTextual()) {
                rootNode = objectMapper.readTree(rootNode.asText());
            }
            String eventType = entity.getEventType();
            JsonNode payloadNode = rootNode != null && rootNode.has("payload") ? rootNode.get("payload") : rootNode;

            DomainEvent domainEvent = switch (eventType) {
                case "USER_CREATED" -> objectMapper.treeToValue(payloadNode, UserCreatedEvent.class);
                case "USER_UPDATED" -> objectMapper.treeToValue(payloadNode, UserUpdatedEvent.class);
                case "ORGANIZATION_CREATED" -> objectMapper.treeToValue(payloadNode, OrganizationCreatedEvent.class);
                case "MEMBER_ROLE_CHANGED" -> objectMapper.treeToValue(payloadNode, MemberRoleChangedEvent.class);
                case "EMAIL_VERIFICATION_REQUESTED" ->
                    objectMapper.treeToValue(payloadNode, EmailVerificationRequestedEvent.class);
                case "PASSWORD_RESET_REQUESTED" -> objectMapper.treeToValue(payloadNode,
                        com.forgeai.identity.domain.event.PasswordResetRequestedEvent.class);
                case "ORGANIZATION_PURGED" -> objectMapper.treeToValue(payloadNode,
                        com.forgeai.identity.domain.event.OrganizationPurgedEvent.class);
                default -> null;
            };

            EventEnvelope<?> envelope;
            if (domainEvent != null) {
                UUID eventId = (rootNode != null && rootNode.has("eventId") && !rootNode.get("eventId").isNull())
                        ? UUID.fromString(rootNode.get("eventId").asText())
                        : entity.getId();
                envelope = EventEnvelope.builder()
                        .eventId(eventId != null ? eventId : UUID.randomUUID())
                        .eventType(domainEvent.getEventType())
                        .aggregateType(domainEvent.getAggregateType())
                        .aggregateId(domainEvent.getAggregateId())
                        .timestamp(domainEvent.getTimestamp() != null ? domainEvent.getTimestamp() : Instant.now())
                        .traceId(entity.getTraceId())
                        .payload(domainEvent)
                        .build();
            } else {
                envelope = rootNode != null
                        ? objectMapper.treeToValue(rootNode, EventEnvelope.class)
                        : objectMapper.readValue(entity.getPayload(), EventEnvelope.class);
            }

            eventPublisher.publish(envelope);

            long latency = System.currentTimeMillis() - start;
            entity.setPublishedAt(Instant.now());
            entity.setStatus("PUBLISHED");
            entity.setNextRetryAt(null);
            entity.setLastError(null);
            saveEntityState(entity);

            if (identityMetrics != null) {
                identityMetrics.recordOutboxSuccess(latency);
            }

            if (structuredLogger != null) {
                Map<String, Object> logMeta = new java.util.HashMap<>();
                logMeta.put("eventId", entity.getId() != null ? entity.getId().toString() : "unknown");
                logMeta.put("eventType", entity.getEventType() != null ? entity.getEventType() : "UNKNOWN");
                logMeta.put("aggregateType", entity.getAggregateType() != null ? entity.getAggregateType() : "UNKNOWN");
                logMeta.put("aggregateId", entity.getAggregateId() != null ? entity.getAggregateId() : "unknown");
                structuredLogger.logEvent("INFO", "outbox.event.published", "publish", "SUCCESS", latency, null,
                        "Published identity outbox event " + entity.getId(), logMeta);
            }

            log.debug("Outbox event successfully published: id={}, type={}", entity.getId(), entity.getEventType());
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - start;
            int newAttemptCount = entity.getAttemptCount() + 1;
            entity.setAttemptCount(newAttemptCount);
            String errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            entity.setLastError(errorMsg);

            int effectiveMax = entity.getMaxAttempts() > 0 ? entity.getMaxAttempts() : maxAttempts;

            if (newAttemptCount >= effectiveMax) {
                entity.setStatus("DEAD_LETTER");
                entity.setDeadLetterAt(Instant.now());
                entity.setNextRetryAt(null);

                if (identityMetrics != null) {
                    identityMetrics.recordOutboxDeadLetter();
                }

                if (structuredLogger != null) {
                    java.util.Map<String, Object> deadMeta = new java.util.HashMap<>();
                    deadMeta.put("eventId", entity.getId() != null ? entity.getId().toString() : null);
                    deadMeta.put("eventType", entity.getEventType());
                    deadMeta.put("attempts", newAttemptCount);
                    deadMeta.put("maxAttempts", effectiveMax);
                    structuredLogger.logEvent("ERROR", "outbox.event.dead_letter", "publish", "DEAD_LETTER", latency,
                            e.getClass().getSimpleName(),
                            "Identity outbox event " + entity.getId() + " reached max attempts (" + newAttemptCount
                                    + "/" + effectiveMax + "): " + errorMsg,
                            deadMeta);
                }
            } else {
                entity.setStatus("RETRYING");
                long backoffSeconds = (long) Math.min(300, Math.pow(2, newAttemptCount));
                entity.setNextRetryAt(Instant.now().plusSeconds(backoffSeconds));

                if (identityMetrics != null) {
                    identityMetrics.recordOutboxRetry();
                }

                if (structuredLogger != null) {
                    java.util.Map<String, Object> retryMeta = new java.util.HashMap<>();
                    retryMeta.put("eventId", entity.getId() != null ? entity.getId().toString() : null);
                    retryMeta.put("eventType", entity.getEventType());
                    retryMeta.put("attempts", newAttemptCount);
                    retryMeta.put("nextRetryInSeconds", backoffSeconds);
                    structuredLogger.logEvent("WARN", "outbox.event.retry", "publish", "RETRYING", latency,
                            e.getClass().getSimpleName(),
                            "Identity outbox event " + entity.getId() + " failed attempt " + newAttemptCount
                                    + "; retrying in " + backoffSeconds + "s: " + errorMsg,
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
}
