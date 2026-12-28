package com.forgeai.testing.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.domain.exception.ResourceNotFoundException;
import com.forgeai.testing.domain.exception.ServiceUnavailableException;
import com.forgeai.testing.domain.model.TestRun;
import com.forgeai.testing.domain.model.TestRunStatus;
import com.forgeai.testing.domain.repository.TestRunRepository;
import com.forgeai.testing.presentation.dto.TestRunStreamEvent;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TestExecutionService {

    private static final String DEFAULT_SHA = "0000000000000000000000000000000000000000";

    private final TestRunRepository testRunRepository;
    private final TestRunEventStreamService eventStreamService;
    private final TenantScopeHelper tenantScopeHelper;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    private final RestTemplate restTemplate = buildRestTemplate();

    private static RestTemplate buildRestTemplate() {
        org.springframework.http.client.SimpleClientHttpRequestFactory factory =
                new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(10000);
        return new RestTemplate(factory);
    }

    @Value("${forgeai.testing.runner.webhook-url:}")
    private String runnerWebhookUrl;

    @Value("${forgeai.testing.runner.webhook-secret:}")
    private String runnerWebhookSecret;

    public record TriggerDispatchCommand(
            @NotNull(message = "Repository ID is required")
            UUID repositoryId,
            String commitSha,
            String branch,
            String workflowId,
            Map<String, Object> inputs
    ) {}

    public record TriggerDispatchResponse(
            TestRun testRun,
            String targetUrl,
            boolean dispatched
    ) {}

    @Transactional
    public TriggerDispatchResponse dispatchTestRun(UUID workspaceId, UUID organizationId, String scope,
                                                   TriggerDispatchCommand command) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        if (runnerWebhookUrl == null || runnerWebhookUrl.isBlank()) {
            throw new ServiceUnavailableException(
                    "CI test runner integration is not configured (forgeai.testing.runner.webhook-url is unset).");
        }

        String sha = command.commitSha() != null && !command.commitSha().isBlank()
                ? command.commitSha().trim()
                : DEFAULT_SHA;
        if (sha.length() < 7 || sha.length() > 40) {
            throw new IllegalArgumentException("Commit SHA must be between 7 and 40 characters");
        }

        Instant now = Instant.now();
        TestRun run = testRunRepository.save(TestRun.builder()
                .workspaceId(tenant.effectiveWorkspaceId())
                .organizationId(tenant.organizationId())
                .scope(tenant.scope())
                .repositoryId(command.repositoryId())
                .commitSha(sha)
                .headBranch(command.branch())
                .workflowName(command.workflowId() != null ? command.workflowId() : "On-Demand Dispatch")
                .triggerEvent("workflow_dispatch")
                .githubRunStatus("queued")
                .status(TestRunStatus.QUEUED)
                .executionMode("AUTOMATED")
                .startedAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build());

        Map<String, Object> payloadMap = Map.of(
                "testRunId", run.getId().toString(),
                "workspaceId", tenant.effectiveWorkspaceId().toString(),
                "repositoryId", command.repositoryId().toString(),
                "commitSha", sha,
                "branch", command.branch() != null ? command.branch() : "main",
                "workflowId", command.workflowId() != null ? command.workflowId() : "",
                "inputs", command.inputs() != null ? command.inputs() : Map.of()
        );

        try {
            String jsonBody = objectMapper.writeValueAsString(payloadMap);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            if (runnerWebhookSecret != null && !runnerWebhookSecret.isBlank()) {
                headers.set("X-ForgeAI-Signature-256", "sha256=" + hmacSha256(runnerWebhookSecret, jsonBody));
            }
            restTemplate.postForEntity(runnerWebhookUrl.trim(), new HttpEntity<>(jsonBody, headers), String.class);
        } catch (Exception ex) {
            log.warn("Failed to dispatch test trigger to {}: {}", runnerWebhookUrl, ex.getMessage());
            throw new ServiceUnavailableException("CI test runner endpoint rejected or failed the trigger dispatch.");
        }

        eventStreamService.publish(new TestRunStreamEvent(
                "RUN_QUEUED",
                tenant.effectiveWorkspaceId(),
                run.getId(),
                run.getRepositoryId(),
                run.getStatus().name(),
                Map.of("branch", command.branch() != null ? command.branch() : "main"),
                now
        ));

        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.trigger.dispatched",
                "TEST_RUN",
                run.getId().toString(),
                "DISPATCH_TEST_TRIGGER",
                "SUCCESS",
                Map.of("repositoryId", command.repositoryId().toString())
        );

        return new TriggerDispatchResponse(run, runnerWebhookUrl, true);
    }

    @Transactional(readOnly = true)
    public SseEmitter subscribeRunEvents(UUID workspaceId, UUID organizationId, String scope, UUID runId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestRun run = testRunRepository.findByIdAndWorkspaceId(runId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test run not found: " + runId));
        return eventStreamService.subscribe(
                tenant.effectiveWorkspaceId(),
                run.getId(),
                run.getStatus() != null ? run.getStatus().name() : "RUNNING");
    }

    private String hmacSha256(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec((secret != null ? secret : "").getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}
