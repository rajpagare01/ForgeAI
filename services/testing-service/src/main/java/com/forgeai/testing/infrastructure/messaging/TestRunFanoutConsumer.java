package com.forgeai.testing.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.application.service.TestRunEventStreamService;
import com.forgeai.testing.presentation.dto.TestRunStreamEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(name = "forgeai.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class TestRunFanoutConsumer {

    private final ObjectMapper objectMapper;
    private final TestRunEventStreamService streamService;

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
