package com.forgeai.testing.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.application.service.TestRunEventPublisher;
import com.forgeai.testing.application.service.TestRunEventStreamService;
import com.forgeai.testing.presentation.dto.TestRunStreamEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(name = "forgeai.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class TestRunFanoutMessaging implements TestRunEventPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final TestRunEventStreamService streamService;

    @Override
    public void publishFanout(TestRunStreamEvent event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            rabbitTemplate.convertAndSend(RabbitMqConfig.TEST_RUN_FANOUT_EXCHANGE, "", json);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize or send test run fanout event", e);
        }
    }

    @RabbitListener(queues = "#{testRunReplicaQueue.name}")
    public void onFanoutMessage(String json) {
        try {
            TestRunStreamEvent event = objectMapper.readValue(json, TestRunStreamEvent.class);
            streamService.dispatchLocal(event);
        } catch (Exception e) {
            log.warn("Ignoring malformed test run fanout event: {}", e.getMessage());
        }
    }
}
