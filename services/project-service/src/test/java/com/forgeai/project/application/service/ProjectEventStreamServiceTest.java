package com.forgeai.project.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.forgeai.project.infrastructure.messaging.IdentityEventConsumer;
import com.forgeai.project.infrastructure.messaging.RabbitMqEventConsumer;
import com.forgeai.project.infrastructure.messaging.SourceControlEventConsumer;
import com.forgeai.project.presentation.dto.ProjectBoardEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class ProjectEventStreamServiceTest {

    private static ProjectBoardEvent sampleEvent() {
        return new ProjectBoardEvent(
                "TASK_MOVED",
                UUID.randomUUID(),
                UUID.randomUUID(),
                "PRJ-101",
                "IN_PROGRESS",
                UUID.randomUUID(),
                Map.of("boardRank", "m"),
                Instant.now()
        );
    }

    @Test
    @DisplayName("Dispatches locally when RabbitMQ fanout is disabled")
    void dispatchesLocallyWhenRabbitMqDisabled() {
        ProjectBoardEventPublisher fanoutPublisher = mock(ProjectBoardEventPublisher.class);
        ProjectEventStreamService service = spy(new ProjectEventStreamService(fanoutPublisher, false));
        ProjectBoardEvent event = sampleEvent();

        service.publish(event);

        verify(service, times(1)).dispatchLocal(event);
        verifyNoInteractions(fanoutPublisher);
    }

    @Test
    @DisplayName("Delegates to RabbitMQ fanout publisher without duplicate local dispatch when enabled")
    void delegatesToFanoutPublisherWithoutDuplicateLocalDispatchWhenEnabled() {
        ProjectBoardEventPublisher fanoutPublisher = mock(ProjectBoardEventPublisher.class);
        ProjectEventStreamService service = spy(new ProjectEventStreamService(fanoutPublisher, true));
        ProjectBoardEvent event = sampleEvent();

        service.publish(event);

        verify(fanoutPublisher, times(1)).publishFanout(event);
        verify(service, never()).dispatchLocal(any());
    }

    @Test
    @DisplayName("Falls back to local dispatch if RabbitMQ fanout publisher fails")
    void fallsBackToLocalDispatchWhenFanoutPublishFails() {
        ProjectBoardEventPublisher fanoutPublisher = mock(ProjectBoardEventPublisher.class);
        doThrow(new IllegalStateException("RabbitMQ down")).when(fanoutPublisher).publishFanout(any());
        ProjectEventStreamService service = spy(new ProjectEventStreamService(fanoutPublisher, true));
        ProjectBoardEvent event = sampleEvent();

        service.publish(event);

        verify(fanoutPublisher, times(1)).publishFanout(event);
        verify(service, times(1)).dispatchLocal(event);
    }

    @Test
    @DisplayName("RabbitMQ fanout listener deserializes ProjectBoardEvent and invokes dispatchLocal")
    void rabbitMqFanoutConsumerInvokesDispatchLocal() throws Exception {
        IdentityEventConsumer identityConsumer = mock(IdentityEventConsumer.class);
        SourceControlEventConsumer sourceControlConsumer = mock(SourceControlEventConsumer.class);
        ProjectEventStreamService streamService = mock(ProjectEventStreamService.class);
        RabbitMqEventConsumer consumer = new RabbitMqEventConsumer(identityConsumer, sourceControlConsumer, streamService);

        ProjectBoardEvent event = sampleEvent();
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        byte[] body = mapper.writeValueAsString(event).getBytes(StandardCharsets.UTF_8);
        Message message = new Message(body, new MessageProperties());

        consumer.onProjectBoardFanoutEvent(message);

        verify(streamService, times(1)).dispatchLocal(argThat(evt ->
                evt != null
                        && event.projectId().equals(evt.projectId())
                        && "TASK_MOVED".equals(evt.eventType())
                        && "PRJ-101".equals(evt.taskKey())));
    }
}
