package com.forgeai.testing.presentation.controller;

import com.forgeai.testing.application.service.TestExecutionService;
import com.forgeai.testing.infrastructure.security.TenantContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class TestExecutionController {

    private final TestExecutionService testExecutionService;

    @PostMapping("/testing/triggers/dispatch")
    public ResponseEntity<TestExecutionService.TriggerDispatchResponse> dispatchTrigger(
            @Valid @RequestBody TestExecutionService.TriggerDispatchCommand command) {
        TestExecutionService.TriggerDispatchResponse response = testExecutionService.dispatchTestRun(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                command);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    @GetMapping(value = "/test-runs/{runId}/events/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamRunEvents(@PathVariable UUID runId) {
        return testExecutionService.subscribeRunEvents(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                runId);
    }
}
