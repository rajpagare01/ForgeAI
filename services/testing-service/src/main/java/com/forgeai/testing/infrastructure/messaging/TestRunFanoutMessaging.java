package com.forgeai.testing.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.application.service.TestRunEventPublisher;
import com.forgeai.testing.presentation.dto.TestRunStreamEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "forgeai.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class TestRunFanoutMessaging implements TestRunEventPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public void publishFanout(TestRunStreamEvent event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            rabbitTemplate.convertAndSend(RabbitMqConfig.TEST_RUN_FANOUT_EXCHANGE, "", json);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize or send test run fanout event", e);
        }
    }
}
