package com.forgeai.project.application.service;

import com.forgeai.project.presentation.dto.ProjectBoardEvent;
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
public class ProjectEventStreamService {

    private static final long SSE_TIMEOUT_MS = 1_800_000L; // 30 minutes

    private final ConcurrentHashMap<UUID, CopyOnWriteArrayList<SseEmitter>> subscribersByProject =
            new ConcurrentHashMap<>();

    private final ProjectBoardEventPublisher fanoutPublisher;
    private final boolean rabbitMqEnabled;

    public ProjectEventStreamService() {
        this(null, false);
    }

    @Autowired
    public ProjectEventStreamService(
            @Autowired(required = false) ProjectBoardEventPublisher fanoutPublisher,
            @Value("${forgeai.rabbitmq.enabled:true}") boolean rabbitMqEnabled) {
        this.fanoutPublisher = fanoutPublisher;
        this.rabbitMqEnabled = rabbitMqEnabled;
    }

    public SseEmitter subscribe(UUID projectId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        CopyOnWriteArrayList<SseEmitter> list = subscribersByProject.computeIfAbsent(
                projectId, ignored -> new CopyOnWriteArrayList<>());
        list.add(emitter);

        Runnable cleanup = () -> removeEmitter(projectId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());

        try {
            emitter.send(SseEmitter.event()
                    .name("CONNECTED")
                    .data(new ProjectBoardEvent(
                            "CONNECTED",
                            projectId,
                            projectId,
                            null,
                            null,
                            null,
                            Map.of("subscribed", true),
                            Instant.now())));
        } catch (IOException ex) {
            removeEmitter(projectId, emitter);
        }
        return emitter;
    }

    public void publish(ProjectBoardEvent event) {
        if (event == null || event.projectId() == null) {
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

    private void dispatchAfterCommit(ProjectBoardEvent event) {
        if (rabbitMqEnabled && fanoutPublisher != null) {
            try {
                fanoutPublisher.publishFanout(event);
                return;
            } catch (Exception ex) {
                log.warn("Failed to publish board event to RabbitMQ fanout exchange, falling back to local dispatch: {}",
                        ex.getMessage());
            }
        }
        dispatchLocal(event);
    }

    @Scheduled(fixedDelay = 25000)
    public void sendHeartbeats() {
        if (subscribersByProject.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, CopyOnWriteArrayList<SseEmitter>> entry : subscribersByProject.entrySet()) {
            UUID projectId = entry.getKey();
            for (SseEmitter emitter : entry.getValue()) {
                try {
                    emitter.send(SseEmitter.event().comment("keepalive"));
                } catch (Exception ex) {
                    removeEmitter(projectId, emitter);
                }
            }
        }
    }

    public int subscriberCount(UUID projectId) {
        List<SseEmitter> list = subscribersByProject.get(projectId);
        return list == null ? 0 : list.size();
    }

    public void dispatchLocal(ProjectBoardEvent event) {
        if (event == null || event.projectId() == null) {
            return;
        }
        CopyOnWriteArrayList<SseEmitter> list = subscribersByProject.get(event.projectId());
        if (list == null || list.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event()
                        .name(event.eventType())
                        .data(event));
            } catch (Exception ex) {
                log.debug("Removing disconnected SSE subscriber for project {}: {}", event.projectId(), ex.getMessage());
                removeEmitter(event.projectId(), emitter);
            }
        }
    }

    private void removeEmitter(UUID projectId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = subscribersByProject.get(projectId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                subscribersByProject.remove(projectId, list);
            }
        }
    }
}
