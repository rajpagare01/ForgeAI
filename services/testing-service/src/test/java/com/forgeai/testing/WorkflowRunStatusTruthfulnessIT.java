package com.forgeai.testing;

import com.forgeai.testing.application.dto.WorkflowRunIngestionRequest;
import com.forgeai.testing.application.service.WorkflowRunIngestionService;
import com.forgeai.testing.domain.model.TestRun;
import com.forgeai.testing.domain.model.TestRunStatus;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataOutboxEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class WorkflowRunStatusTruthfulnessIT {

    @Autowired
    private WorkflowRunIngestionService ingestionService;

    @Autowired
    private SpringDataOutboxEventRepository outboxEventRepository;

    private WorkflowRunIngestionRequest buildRequest(Long runId, Integer runNumber, String status, String conclusion) {
        UUID orgId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID repoId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        return WorkflowRunIngestionRequest.builder()
                .organizationId(orgId)
                .workspaceId(orgId)
                .scope("ORGANIZATION")
                .repositoryId(repoId)
                .workflowRunId(runId)
                .workflowName("CI Pipeline")
                .runNumber(runNumber)
                .status(status)
                .conclusion(conclusion)
                .headBranch("main")
                .headSha("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
                .triggerEvent("pull_request")
                .runStartedAt(Instant.now().minusSeconds(30))
                .completedAt("completed".equalsIgnoreCase(status) ? Instant.now() : null)
                .build();
    }

    @Test
    @DisplayName("Findings 6, 10, 14: Cancelled, skipped, neutral, and missing/unknown conclusions never become PASSED and emit no TEST_RUN_COMPLETED")
    void mapsNonPassingConclusionsTruthfullyWithoutFabricatingPassedStatus() {
        long outboxBefore = outboxEventRepository.count();

        TestRun cancelled = ingestionService.ingestWorkflowRun(buildRequest(9001L, 41, "completed", "cancelled"));
        assertThat(cancelled.getStatus()).isEqualTo(TestRunStatus.CANCELLED);
        assertThat(cancelled.getConclusion()).isEqualTo("cancelled");
        assertThat(cancelled.getPassedTests()).isZero();
        assertThat(cancelled.getRunNumber()).isEqualTo(41);

        TestRun skipped = ingestionService.ingestWorkflowRun(buildRequest(9002L, 42, "completed", "skipped"));
        assertThat(skipped.getStatus()).isEqualTo(TestRunStatus.SKIPPED);
        assertThat(skipped.getConclusion()).isEqualTo("skipped");
        assertThat(skipped.getPassedTests()).isZero();

        TestRun neutral = ingestionService.ingestWorkflowRun(buildRequest(9003L, 43, "completed", "neutral"));
        assertThat(neutral.getStatus()).isEqualTo(TestRunStatus.NEUTRAL);
        assertThat(neutral.getConclusion()).isEqualTo("neutral");
        assertThat(neutral.getPassedTests()).isZero();

        TestRun missingConclusion = ingestionService.ingestWorkflowRun(buildRequest(9004L, 44, "completed", null));
        assertThat(missingConclusion.getStatus()).isEqualTo(TestRunStatus.UNVERIFIED);
        assertThat(missingConclusion.getConclusion()).isNull();
        assertThat(missingConclusion.getPassedTests()).isZero();

        TestRun unknownConclusion = ingestionService.ingestWorkflowRun(buildRequest(9005L, 45, "completed", "stale"));
        assertThat(unknownConclusion.getStatus()).isEqualTo(TestRunStatus.UNVERIFIED);
        assertThat(unknownConclusion.getConclusion()).isEqualTo("stale");
        assertThat(unknownConclusion.getPassedTests()).isZero();

        // None of the non-passing runs above may emit TEST_RUN_COMPLETED
        long completedEventsAfterNonPassing = outboxEventRepository.findAll().stream()
                .filter(e -> "TEST_RUN_COMPLETED".equals(e.getEventType())
                        && (e.getAggregateId().equals(cancelled.getId().toString())
                        || e.getAggregateId().equals(skipped.getId().toString())
                        || e.getAggregateId().equals(neutral.getId().toString())
                        || e.getAggregateId().equals(missingConclusion.getId().toString())
                        || e.getAggregateId().equals(unknownConclusion.getId().toString())))
                .count();
        assertThat(completedEventsAfterNonPassing).isZero();
        assertThat(outboxEventRepository.count()).isEqualTo(outboxBefore);

        // Action required / timed out map to FAILED + emit TEST_RUN_FAILED
        TestRun actionReq = ingestionService.ingestWorkflowRun(buildRequest(9006L, 46, "completed", "action_required"));
        assertThat(actionReq.getStatus()).isEqualTo(TestRunStatus.FAILED);
        assertThat(actionReq.getFailedTests()).isEqualTo(1);

        // Only explicit conclusion=success becomes PASSED and emits TEST_RUN_COMPLETED
        TestRun passed = ingestionService.ingestWorkflowRun(buildRequest(9007L, 47, "completed", "success"));
        assertThat(passed.getStatus()).isEqualTo(TestRunStatus.PASSED);
        assertThat(passed.getPassedTests()).isEqualTo(1);
        assertThat(passed.getRunNumber()).isEqualTo(47);
        assertThat(outboxEventRepository.findAll().stream()
                .filter(e -> "TEST_RUN_COMPLETED".equals(e.getEventType())
                        && e.getAggregateId().equals(passed.getId().toString())))
                .hasSize(1);
    }
}
