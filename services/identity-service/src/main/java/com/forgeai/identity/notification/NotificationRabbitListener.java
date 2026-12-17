package com.forgeai.identity.notification;

import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
@ConditionalOnProperty(name = "forgeai.rabbitmq.enabled", havingValue = "true")
@RequiredArgsConstructor
public class NotificationRabbitListener {

    private final NotificationStreamService streamService;
    private final NotificationDomainEventListener domainEventListener;

    @RabbitListener(queues = "#{notificationFanoutReplicaQueue.name}")
    public void onNotificationStreamFanout(Message message) {
        streamService.onFanoutMessage(new String(message.getBody(), StandardCharsets.UTF_8));
    }

    @RabbitListener(queues = NotificationRabbitConfig.NOTIFICATION_DOMAIN_EVENTS_QUEUE)
    public void onDomainEvent(Message message) {
        domainEventListener.handleRawJsonEvent(new String(message.getBody(), StandardCharsets.UTF_8));
    }
}
