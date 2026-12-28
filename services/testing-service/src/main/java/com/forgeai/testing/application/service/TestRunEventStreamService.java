package com.forgeai.testing.application.service;

import com.forgeai.testing.presentation.dto.TestRunStreamEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
@Service
public class TestRunEventStreamService {

    private static final long SSE_TIMEOUT_MS = 1_800_000L;

    private final ConcurrentHashMap<UUID, CopyOnWriteArrayList<SseEmitter>> subscribersByRun =
            new ConcurrentHashMap<>();

    private final TestRunEventPublisher fanoutPublisher;
    private final boolean rabbitMqEnabled;

    public TestRunEventStreamService() {
        this(null, false);
    }

    @Autowired
    public TestRunEventStreamService(
            @Autowired(required = false) TestRunEventPublisher fanoutPublisher,
            @Value("${forgeai.rabbitmq.enabled:true}") boolean rabbitMqEnabled) {
        this.fanoutPublisher = fanoutPublisher;
        this.rabbitMqEnabled = rabbitMqEnabled;
    }

    public SseEmitter subscribe(UUID workspaceId, UUID runId, String currentStatus) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        subscribersByRun.computeIfAbsent(runId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        Runnable cleanup = () -> removeEmitter(runId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());

        try {
            emitter.send(SseEmitter.event()
                    .name("CONNECTED")
                    .data(new TestRunStreamEvent(
                            "CONNECTED",
                            workspaceId,
                            runId,
                            null,
                            currentStatus,
                            Map.of("subscribed", true),
                            Instant.now())));
        } catch (IOException ex) {
            removeEmitter(runId, emitter);
        }
        return emitter;
    }

    public void publish(TestRunStreamEvent event) {
        if (event == null || event.testRunId() == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatchAfterCommit(event);
                }
            });
        } else {
            dispatchAfterCommit(event);
        }
    }

    private void dispatchAfterCommit(TestRunStreamEvent event) {
        if (rabbitMqEnabled && fanoutPublisher != null) {
            try {
                fanoutPublisher.publishFanout(event);
                return;
            } catch (Exception ex) {
                log.warn("Failed to publish test run SSE event to RabbitMQ fanout, falling back to local dispatch: {}",
                        ex.getMessage());
            }
        }
        dispatchLocal(event);
    }

    public void dispatchLocal(TestRunStreamEvent event) {
        if (event == null || event.testRunId() == null) {
            return;
        }
        List<SseEmitter> emitters = subscribersByRun.get(event.testRunId());
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                synchronized (emitter) {
                    emitter.send(SseEmitter.event().name(event.eventType()).data(event));
                }
            } catch (Exception ex) {
                removeEmitter(event.testRunId(), emitter);
                safeCompleteWithError(emitter, ex);
            }
        }
    }

    @Scheduled(fixedRate = 25_000)
    public void sendHeartbeats() {
        subscribersByRun.forEach((runId, emitters) -> {
            for (SseEmitter emitter : emitters) {
                try {
                    synchronized (emitter) {
                        emitter.send(SseEmitter.event().comment("keepalive"));
                    }
                } catch (Exception ex) {
                    removeEmitter(runId, emitter);
                    safeCompleteWithError(emitter, ex);
                }
            }
        });
    }

    private void safeCompleteWithError(SseEmitter emitter, Exception ex) {
        try {
            emitter.completeWithError(ex);
        } catch (Exception ignored) {
            // emitter may already be closed
        }
    }

    private void removeEmitter(UUID runId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = subscribersByRun.get(runId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                subscribersByRun.remove(runId, list);
            }
        }
    }

    public int subscriberCount(UUID runId) {
        CopyOnWriteArrayList<SseEmitter> list = subscribersByRun.get(runId);
        return list != null ? list.size() : 0;
    }
}
