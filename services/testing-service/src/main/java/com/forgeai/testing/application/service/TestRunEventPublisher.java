package com.forgeai.testing.application.service;

import com.forgeai.testing.presentation.dto.TestRunStreamEvent;

public interface TestRunEventPublisher {
    void publishFanout(TestRunStreamEvent event);
}
