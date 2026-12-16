package com.forgeai.project.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.forgeai.project.application.service.ProjectBoardEventPublisher;
import com.forgeai.project.presentation.dto.ProjectBoardEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(name = "forgeai.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
public class RabbitMqProjectBoardEventPublisher implements ProjectBoardEventPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    public RabbitMqProjectBoardEventPublisher(
            RabbitTemplate rabbitTemplate,
            @Autowired(required = false) ObjectMapper objectMapper) {
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper != null
                ? objectMapper
                : new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    @Override
    public void publishFanout(ProjectBoardEvent event) {
        if (event == null || event.projectId() == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(event);
            rabbitTemplate.convertAndSend(RabbitMqConfig.PROJECT_BOARD_FANOUT_EXCHANGE, "", json);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to publish project board fanout event", ex);
        }
    }
}
