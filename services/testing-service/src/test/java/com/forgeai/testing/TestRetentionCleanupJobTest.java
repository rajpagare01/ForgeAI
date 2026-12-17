package com.forgeai.testing;

import com.forgeai.testing.application.service.TestRetentionCleanupJob;
import com.forgeai.testing.domain.model.*;
import com.forgeai.testing.domain.repository.*;
import com.forgeai.testing.infrastructure.storage.LocalTestArtifactStorageAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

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

    @Test
    @DisplayName("scheduledCleanup executes transactionally and prunes workspaces without explicit policies using 90d/30d defaults")
    void scheduledCleanupPrunesDefaultPolicyWorkspaceWithoutTransactionRequiredException() {
        UUID wsNoPolicy = UUID.randomUUID();
        UUID repoId = UUID.randomUUID();

        TestSuite suite = testSuiteRepository.save(TestSuite.builder()
                .workspaceId(wsNoPolicy).organizationId(wsNoPolicy).scope("ORGANIZATION")
                .repositoryId(repoId).name("DefaultPolicySuite").framework("JUNIT").build());
        TestCase tc = testCaseRepository.save(TestCase.builder()
                .workspaceId(wsNoPolicy).organizationId(wsNoPolicy).scope("ORGANIZATION")
                .suiteId(suite.getId()).name("defaultRetentionTest").build());

        Instant expiredTime = Instant.now().minus(95, ChronoUnit.DAYS);
        TestRun oldRun = testRunRepository.save(TestRun.builder()
                .workspaceId(wsNoPolicy).organizationId(wsNoPolicy).scope("ORGANIZATION").repositoryId(repoId)
                .commitSha("8888888888888888888888888888888888888888").status(TestRunStatus.PASSED)
                .totalTests(1).passedTests(1).startedAt(expiredTime).createdAt(expiredTime).build());

        TestResult oldResult = testResultRepository.save(TestResult.builder()
                .workspaceId(wsNoPolicy).organizationId(wsNoPolicy).scope("ORGANIZATION")
                .testRunId(oldRun.getId()).testCaseId(tc.getId())
                .status(TestResultStatus.PASSED).durationMs(25L).createdAt(expiredTime).build());

        String key = storageAdapter.store(wsNoPolicy, oldRun.getId(), "trace.log", "trace".getBytes(StandardCharsets.UTF_8));
        TestResultArtifact artifact = artifactRepository.save(TestResultArtifact.builder()
                .workspaceId(wsNoPolicy).organizationId(wsNoPolicy).scope("ORGANIZATION")
                .testRunId(oldRun.getId()).testResultId(oldResult.getId())
                .artifactType(ArtifactType.CONSOLE_LOG).fileName("trace.log").contentType("text/plain")
                .sizeBytes(5L).storageKey(key).createdAt(expiredTime).build());

        cleanupJob.scheduledCleanup();

        assertThat(artifactRepository.findByIdAndWorkspaceId(artifact.getId(), wsNoPolicy)).isEmpty();
        assertThat(testResultRepository.findAllByWorkspaceIdAndTestRunId(wsNoPolicy, oldRun.getId())).isEmpty();
        assertThat(testRunRepository.findByIdAndWorkspaceId(oldRun.getId(), wsNoPolicy)).isPresent();
    }

    @Test
    @DisplayName("Distributed lock uses unique ownership token and atomic Lua script on release")
    @SuppressWarnings("unchecked")
    void distributedLockUsesTokenAndLuaRelease() {
        TestRetentionPolicyRepository policyRepo = Mockito.mock(TestRetentionPolicyRepository.class);
        TestResultArtifactRepository artifactRepo = Mockito.mock(TestResultArtifactRepository.class);
        TestResultRepository resultRepo = Mockito.mock(TestResultRepository.class);
        TestRunRepository runRepo = Mockito.mock(TestRunRepository.class);
        LocalTestArtifactStorageAdapter mockStorage = Mockito.mock(LocalTestArtifactStorageAdapter.class);
        StringRedisTemplate redisTemplate = Mockito.mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = Mockito.mock(ValueOperations.class);

        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        when(policyRepo.findAll()).thenReturn(List.of());
        when(runRepo.findDistinctWorkspaceIds()).thenReturn(List.of());

        TestRetentionCleanupJob job = new TestRetentionCleanupJob(
                policyRepo, artifactRepo, resultRepo, runRepo, mockStorage, redisTemplate, null);
        job.scheduledCleanup();

        org.mockito.ArgumentCaptor<String> acquiredToken = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(valueOps).setIfAbsent(eq("forgeai:testing:retention:cleanup:lock"), acquiredToken.capture(), any());
        verify(redisTemplate, never()).delete(anyString());
        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of("forgeai:testing:retention:cleanup:lock")), eq(acquiredToken.getValue()));

        // Held by another replica -> skip cleanup and do not release someone else's lock
        Mockito.reset(policyRepo, redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any())).thenReturn(false);

        job.scheduledCleanup();

        verify(policyRepo, never()).findAll();
        verify(redisTemplate, never()).execute(any(RedisScript.class), anyList(), any());
    }
}
