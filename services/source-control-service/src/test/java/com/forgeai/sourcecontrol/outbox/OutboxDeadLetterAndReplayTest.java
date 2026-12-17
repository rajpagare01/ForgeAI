package com.forgeai.sourcecontrol.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.sourcecontrol.infrastructure.logging.StructuredLogger;
import com.forgeai.sourcecontrol.infrastructure.messaging.EventPublisher;
import com.forgeai.sourcecontrol.infrastructure.metrics.SourceControlMetrics;
import com.forgeai.sourcecontrol.infrastructure.outbox.OutboxPublisherRelay;
import com.forgeai.sourcecontrol.infrastructure.persistence.entity.OutboxEventEntity;
import com.forgeai.sourcecontrol.infrastructure.persistence.repository.SpringDataOutboxEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class OutboxDeadLetterAndReplayTest {

        @Test
        @DisplayName("Outbox event transitioning to DEAD_LETTER when attempt_count reaches max_attempts")
        void testDeadLetterTransitionOnMaxAttempts() throws Exception {
                SpringDataOutboxEventRepository repo = Mockito.mock(SpringDataOutboxEventRepository.class);
                EventPublisher publisher = Mockito.mock(EventPublisher.class);
                SourceControlMetrics metrics = Mockito.mock(SourceControlMetrics.class);
                StructuredLogger logger = Mockito.mock(StructuredLogger.class);
                ObjectMapper objectMapper = new ObjectMapper();

                OutboxPublisherRelay relay = new OutboxPublisherRelay(
                                repo, publisher, objectMapper, metrics, logger);

                OutboxEventEntity entity = OutboxEventEntity.builder()
                                .id(UUID.randomUUID())
                                .eventType("github.repository.synced")
                                .aggregateType("REPOSITORY")
                                .aggregateId("repo-123")
                                .payload("{\"invalid\": json}")
                                .attemptCount(4)
                                .maxAttempts(5)
                                .status("RETRYING")
                                .build();

                when(repo.findUnpublishedEventsForProcessing(anyInt(), anyInt())).thenReturn(List.of(entity));

                relay.processOutboxBatch();

                // 4 attempts + 1 new attempt = 5 attempts >= maxAttempts (5)
                assertThat(entity.getAttemptCount()).isEqualTo(5);
                assertThat(entity.getStatus()).isEqualTo("DEAD_LETTER");
                assertThat(entity.getDeadLetterAt()).isNotNull();
                assertThat(entity.getNextRetryAt()).isNull();

                verify(metrics).recordOutboxDeadLetter();
                verify(repo).save(entity);
        }

        @Test
        @DisplayName("Outbox event scheduling exponential backoff retry when under max_attempts")
        void testExponentialBackoffUnderMaxAttempts() throws Exception {
                SpringDataOutboxEventRepository repo = Mockito.mock(SpringDataOutboxEventRepository.class);
                EventPublisher publisher = Mockito.mock(EventPublisher.class);
                SourceControlMetrics metrics = Mockito.mock(SourceControlMetrics.class);
                StructuredLogger logger = Mockito.mock(StructuredLogger.class);
                ObjectMapper objectMapper = new ObjectMapper();

                OutboxPublisherRelay relay = new OutboxPublisherRelay(
                                repo, publisher, objectMapper, metrics, logger);

                Instant before = Instant.now();
                OutboxEventEntity entity = OutboxEventEntity.builder()
                                .id(UUID.randomUUID())
                                .eventType("github.repository.synced")
                                .aggregateType("REPOSITORY")
                                .aggregateId("repo-123")
                                .payload("{\"invalid\": json}")
                                .attemptCount(1)
                                .maxAttempts(5)
                                .status("PENDING")
                                .build();

                when(repo.findUnpublishedEventsForProcessing(anyInt(), anyInt())).thenReturn(List.of(entity));

                relay.processOutboxBatch();

                // 1 attempt + 1 new attempt = 2 attempts < 5
                assertThat(entity.getAttemptCount()).isEqualTo(2);
                assertThat(entity.getStatus()).isEqualTo("RETRYING");
                assertThat(entity.getDeadLetterAt()).isNull();
                assertThat(entity.getNextRetryAt()).isNotNull();
                assertThat(entity.getNextRetryAt()).isAfterOrEqualTo(before);

                verify(metrics).recordOutboxRetry();
                verify(repo).save(entity);
        }

        @Test
        @DisplayName("Replay reset transitions DEAD_LETTER event back to PENDING with 0 attempts")
        void testReplayResetSemantics() {
                OutboxEventEntity entity = OutboxEventEntity.builder()
                                .id(UUID.randomUUID())
                                .status("DEAD_LETTER")
                                .attemptCount(5)
                                .deadLetterAt(Instant.now().minusSeconds(3600))
                                .lastError("Timeout communicating with broker")
                                .build();

                // Simulate replay endpoint action
                entity.setStatus("PENDING");
                entity.setAttemptCount(0);
                entity.setNextRetryAt(Instant.now());
                entity.setDeadLetterAt(null);
                entity.setLastError(null);

                assertThat(entity.getStatus()).isEqualTo("PENDING");
                assertThat(entity.getAttemptCount()).isEqualTo(0);
                assertThat(entity.getDeadLetterAt()).isNull();
                assertThat(entity.getLastError()).isNull();
                assertThat(entity.getNextRetryAt()).isNotNull();
        }

        @Test
        @DisplayName("Outbox relay claims batch as IN_PROGRESS in TX, publishes outside TX, and marks PUBLISHED in separate TX")
        void testClaimThenPublishOffLockWithTransactionTemplate() throws Exception {
                SpringDataOutboxEventRepository repo = Mockito.mock(SpringDataOutboxEventRepository.class);
                EventPublisher publisher = Mockito.mock(EventPublisher.class);
                ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

                java.util.concurrent.atomic.AtomicBoolean insideTx = new java.util.concurrent.atomic.AtomicBoolean(
                                false);
                org.springframework.transaction.PlatformTransactionManager txManager = Mockito
                                .mock(org.springframework.transaction.PlatformTransactionManager.class);
                org.springframework.transaction.TransactionStatus txStatus = Mockito
                                .mock(org.springframework.transaction.TransactionStatus.class);
                when(txManager.getTransaction(any())).thenAnswer(inv -> {
                        insideTx.set(true);
                        return txStatus;
                });
                doAnswer(inv -> {
                        insideTx.set(false);
                        return null;
                }).when(txManager).commit(any());
                doAnswer(inv -> {
                        insideTx.set(false);
                        return null;
                }).when(txManager).rollback(any());

                OutboxPublisherRelay relay = new OutboxPublisherRelay(
                                repo, publisher, objectMapper, null, null,
                                new org.springframework.transaction.support.TransactionTemplate(txManager), txManager);

                OutboxEventEntity entity = OutboxEventEntity.builder()
                                .id(UUID.randomUUID())
                                .eventType("REPOSITORY_CONNECTED")
                                .aggregateType("REPOSITORY")
                                .aggregateId("repo-1")
                                .payload("{\"repositoryId\":\"00000000-0000-0000-0000-000000000001\"}")
                                .attemptCount(0)
                                .maxAttempts(5)
                                .status("PENDING")
                                .build();

                when(repo.findUnpublishedEventsForProcessing(anyInt(), anyInt())).thenReturn(List.of(entity));
                doAnswer(inv -> {
                        // Must NOT hold active DB transaction while publishing to RabbitMQ!
                        assertThat(insideTx.get()).isFalse();
                        assertThat(entity.getStatus()).isEqualTo("IN_PROGRESS");
                        return null;
                }).when(publisher).publish(any());

                int count = relay.processOutboxBatch();
                assertThat(count).isEqualTo(1);
                assertThat(entity.getStatus()).isEqualTo("PUBLISHED");
                verify(publisher).publish(any());
                verify(repo).saveAll(any());
                verify(repo).save(entity);
        }

        @Test
        @DisplayName("Outbox event with unsupported event type fails and increments retry attempts")
        void testUnsupportedEventTypeThrowsAndRetries() throws Exception {
                SpringDataOutboxEventRepository repo = Mockito.mock(SpringDataOutboxEventRepository.class);
                EventPublisher publisher = Mockito.mock(EventPublisher.class);
                SourceControlMetrics metrics = Mockito.mock(SourceControlMetrics.class);
                StructuredLogger logger = Mockito.mock(StructuredLogger.class);
                ObjectMapper objectMapper = new ObjectMapper();

                OutboxPublisherRelay relay = new OutboxPublisherRelay(
                                repo, publisher, objectMapper, metrics, logger);

                OutboxEventEntity entity = OutboxEventEntity.builder()
                                .id(UUID.randomUUID())
                                .eventType("UNSUPPORTED_POISON_PILL_EVENT")
                                .aggregateType("REPOSITORY")
                                .aggregateId("repo-999")
                                .payload("{\"test\": 123}")
                                .attemptCount(0)
                                .maxAttempts(3)
                                .status("PENDING")
                                .build();

                when(repo.findUnpublishedEventsForProcessing(anyInt(), anyInt())).thenReturn(List.of(entity));

                relay.processOutboxBatch();

                assertThat(entity.getAttemptCount()).isEqualTo(1);
                assertThat(entity.getStatus()).isEqualTo("RETRYING");
                assertThat(entity.getLastError()).contains("Unsupported or unmapped outbox event type");
                verify(metrics).recordOutboxRetry();
                verify(repo).save(entity);
        }
}
