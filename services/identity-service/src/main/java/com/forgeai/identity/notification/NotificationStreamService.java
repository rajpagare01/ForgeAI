package com.forgeai.identity.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
@Service
public class NotificationStreamService {

    public static final String NOTIFICATION_FANOUT_EXCHANGE = "forgeai.notifications.fanout";
    private static final long SSE_TIMEOUT_MS = 30L * 60L * 1000L;

    private final ConcurrentHashMap<UUID, CopyOnWriteArrayList<SseEmitter>> emittersByUser = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;
    private final RabbitTemplate rabbitTemplate;
    private final boolean rabbitEnabled;

    @Autowired
    public NotificationStreamService(
            ObjectMapper objectMapper,
            @Autowired(required = false) RabbitTemplate rabbitTemplate,
            @Value("${forgeai.rabbitmq.enabled:false}") boolean rabbitEnabled) {
        this.objectMapper = objectMapper;
        this.rabbitTemplate = rabbitTemplate;
        this.rabbitEnabled = rabbitEnabled;
    }

    public record NotificationStreamPayload(
            UUID userId,
            String eventType,
            Object data,
            Instant timestamp
    ) {}

    public SseEmitter subscribe(UUID userId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        emittersByUser.computeIfAbsent(userId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        emitter.onCompletion(() -> removeEmitter(userId, emitter));
        emitter.onTimeout(() -> removeEmitter(userId, emitter));
        emitter.onError(err -> removeEmitter(userId, emitter));

        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of("userId", userId.toString(), "timestamp", Instant.now().toString())));
        } catch (IOException ignored) {
            removeEmitter(userId, emitter);
        }
        return emitter;
    }

    public void publishToUser(UUID userId, String eventType, Object data) {
        if (userId == null) {
            return;
        }
        NotificationStreamPayload payload = new NotificationStreamPayload(userId, eventType, data, Instant.now());
        if (rabbitEnabled && rabbitTemplate != null) {
            try {
                String json = objectMapper.writeValueAsString(payload);
                rabbitTemplate.convertAndSend(NOTIFICATION_FANOUT_EXCHANGE, "", json);
                return;
            } catch (Exception e) {
                log.warn("RabbitMQ notification fanout failed ({}); falling back to local SSE dispatch", e.getMessage());
            }
        }
        dispatchLocal(payload);
    }

    public void dispatchLocal(NotificationStreamPayload payload) {
        if (payload == null || payload.userId() == null) {
            return;
        }
        CopyOnWriteArrayList<SseEmitter> list = emittersByUser.get(payload.userId());
        if (list == null || list.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event()
                        .name(payload.eventType() != null ? payload.eventType() : "notification")
                        .data(payload.data()));
            } catch (Exception e) {
                removeEmitter(payload.userId(), emitter);
            }
        }
    }

    public void onFanoutMessage(String json) {
        try {
            NotificationStreamPayload payload = objectMapper.readValue(json, NotificationStreamPayload.class);
            dispatchLocal(payload);
        } catch (Exception e) {
            log.debug("Failed to deserialize notification fanout message: {}", e.getMessage());
        }
    }

    private void removeEmitter(UUID userId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = emittersByUser.get(userId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                emittersByUser.remove(userId, list);
            }
        }
    }
}
