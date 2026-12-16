package com.forgeai.testing;

import com.forgeai.testing.application.service.TestRetentionCleanupJob;
import com.forgeai.testing.domain.model.*;
import com.forgeai.testing.domain.repository.*;
import com.forgeai.testing.infrastructure.storage.LocalTestArtifactStorageAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "forgeai.testing.retention.enabled=true")
@ActiveProfiles("test")
class TestRetentionCleanupJobTest {

    @Autowired
    private TestRetentionCleanupJob cleanupJob;

    @Autowired
    private TestRetentionPolicyRepository retentionPolicyRepository;

    @Autowired
    private TestRunRepository testRunRepository;

    @Autowired
    private TestSuiteRepository testSuiteRepository;

    @Autowired
    private TestCaseRepository testCaseRepository;

    @Autowired
    private TestResultRepository testResultRepository;

    @Autowired
    private TestResultArtifactRepository artifactRepository;

    @Autowired
    private LocalTestArtifactStorageAdapter storageAdapter;

    @Test
    @DisplayName("Retention cleanup prunes expired artifacts and raw results while preserving TestRun summary audit records")
    void prunesExpiredArtifactsAndResultsButKeepsRuns() {
        UUID wsId = UUID.randomUUID();
        UUID repoId = UUID.randomUUID();

        retentionPolicyRepository.save(TestRetentionPolicy.builder()
                .workspaceId(wsId)
                .organizationId(wsId)
                .scope("ORGANIZATION")
                .retainDays(10)
                .retainArtifactsDays(5)
                .build());

        TestSuite suite = testSuiteRepository.save(TestSuite.builder()
                .workspaceId(wsId).organizationId(wsId).scope("ORGANIZATION")
                .repositoryId(repoId).name("RetentionSuite").framework("JUNIT").build());
        TestCase tc = testCaseRepository.save(TestCase.builder()
                .workspaceId(wsId).organizationId(wsId).scope("ORGANIZATION")
                .suiteId(suite.getId()).name("oldTest").build());

        Instant oldTime = Instant.now().minus(20, ChronoUnit.DAYS);
        TestRun oldRun = testRunRepository.save(TestRun.builder()
                .workspaceId(wsId).organizationId(wsId).scope("ORGANIZATION").repositoryId(repoId)
                .commitSha("9999999999999999999999999999999999999999").status(TestRunStatus.PASSED)
                .totalTests(1).passedTests(1).startedAt(oldTime).createdAt(oldTime).build());

        TestResult oldResult = testResultRepository.save(TestResult.builder()
                .workspaceId(wsId).organizationId(wsId).scope("ORGANIZATION")
                .testRunId(oldRun.getId()).testCaseId(tc.getId())
                .status(TestResultStatus.PASSED).durationMs(50L).createdAt(oldTime).build());

        String key = storageAdapter.store(wsId, oldRun.getId(), "old.png", "oldbytes".getBytes(StandardCharsets.UTF_8));
        TestResultArtifact artifact = artifactRepository.save(TestResultArtifact.builder()
                .workspaceId(wsId).organizationId(wsId).scope("ORGANIZATION")
                .testRunId(oldRun.getId()).testResultId(oldResult.getId())
                .artifactType(ArtifactType.SCREENSHOT).fileName("old.png").contentType("image/png")
                .sizeBytes(8L).storageKey(key).createdAt(oldTime).build());

        TestRetentionCleanupJob.CleanupSummary summary = cleanupJob.runCleanupOnce();
        assertThat(summary.prunedArtifacts()).isGreaterThanOrEqualTo(1);
        assertThat(summary.prunedResults()).isGreaterThanOrEqualTo(1);

        assertThat(artifactRepository.findByIdAndWorkspaceId(artifact.getId(), wsId)).isEmpty();
        assertThat(testResultRepository.findAllByWorkspaceIdAndTestRunId(wsId, oldRun.getId())).isEmpty();
        // Summary TestRun record preserved!
        assertThat(testRunRepository.findByIdAndWorkspaceId(oldRun.getId(), wsId)).isPresent();
    }
}
