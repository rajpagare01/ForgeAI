package com.forgeai.testing;

import com.forgeai.testing.application.service.TestRunEventPublisher;
import com.forgeai.testing.application.service.TestRunEventStreamService;
import com.forgeai.testing.presentation.dto.TestRunStreamEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class TestRunEventStreamServiceTest {

    @Test
    @DisplayName("SSE stream delegates to RabbitMQ fanout publisher when enabled and dispatches locally when disabled")
    void dispatchesViaFanoutOrLocalCleanly() {
        UUID wsId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID repoId = UUID.randomUUID();

        // 1. Disabled RabbitMQ -> local dispatch skips publisher cleanly
        TestRunEventPublisher publisher = mock(TestRunEventPublisher.class);
        TestRunEventStreamService localService = new TestRunEventStreamService(publisher, false);
        SseEmitter emitter = localService.subscribe(wsId, runId, "RUNNING");
        assertThat(emitter).isNotNull();
        assertThat(localService.subscriberCount(runId)).isEqualTo(1);

        TestRunStreamEvent ev = new TestRunStreamEvent(
                "RUN_COMPLETED", wsId, runId, repoId, "PASSED", Map.of("passedTests", 3), Instant.now());
        localService.publish(ev);
        verifyNoInteractions(publisher);

        // 2. Enabled RabbitMQ -> publishes to fanout exchange
        TestRunEventStreamService fanoutService = new TestRunEventStreamService(publisher, true);
        fanoutService.publish(ev);
        verify(publisher, times(1)).publishFanout(ev);
    }
}
