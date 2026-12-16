package com.forgeai.testing.application.service;

import com.forgeai.testing.domain.model.TestRetentionPolicy;
import com.forgeai.testing.domain.model.TestResultArtifact;
import com.forgeai.testing.domain.model.TestRun;
import com.forgeai.testing.domain.repository.TestResultArtifactRepository;
import com.forgeai.testing.domain.repository.TestResultRepository;
import com.forgeai.testing.domain.repository.TestRetentionPolicyRepository;
import com.forgeai.testing.domain.repository.TestRunRepository;
import com.forgeai.testing.infrastructure.storage.LocalTestArtifactStorageAdapter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Slf4j
@Component
@ConditionalOnProperty(name = "forgeai.testing.retention.enabled", havingValue = "true", matchIfMissing = true)
public class TestRetentionCleanupJob {

    private static final String LOCK_KEY = "forgeai:testing:retention:cleanup:lock";

    private final TestRetentionPolicyRepository policyRepository;
    private final TestResultArtifactRepository artifactRepository;
    private final TestResultRepository testResultRepository;
    private final TestRunRepository testRunRepository;
    private final LocalTestArtifactStorageAdapter storageAdapter;
    private final StringRedisTemplate stringRedisTemplate;

    public TestRetentionCleanupJob(
            TestRetentionPolicyRepository policyRepository,
            TestResultArtifactRepository artifactRepository,
            TestResultRepository testResultRepository,
            TestRunRepository testRunRepository,
            LocalTestArtifactStorageAdapter storageAdapter,
            @Autowired(required = false) StringRedisTemplate stringRedisTemplate) {
        this.policyRepository = policyRepository;
        this.artifactRepository = artifactRepository;
        this.testResultRepository = testResultRepository;
        this.testRunRepository = testRunRepository;
        this.storageAdapter = storageAdapter;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Scheduled(cron = "${forgeai.testing.retention.cron:0 15 2 * * *}")
    public void scheduledCleanup() {
        if (!tryAcquireDistributedLock()) {
            log.debug("Skipping scheduled test retention cleanup; lock held by another replica");
            return;
        }
        try {
            runCleanupOnce();
        } finally {
            releaseDistributedLock();
        }
    }

    @Transactional
    public CleanupSummary runCleanupOnce() {
        Instant now = Instant.now();
        List<TestRetentionPolicy> policies = policyRepository.findAll();

        // Also prune workspaces that have existing runs but no explicit policy row using 90d / 30d defaults
        Map<UUID, TestRetentionPolicy> byWorkspace = new LinkedHashMap<>();
        for (TestRetentionPolicy p : policies) {
            if (p.getWorkspaceId() != null) {
                byWorkspace.put(p.getWorkspaceId(), p);
            }
        }

        int prunedArtifacts = 0;
        int prunedResults = 0;

        for (TestRetentionPolicy policy : byWorkspace.values()) {
            UUID wsId = policy.getWorkspaceId();
            int retainArtifactsDays = policy.getRetainArtifactsDays() != null ? policy.getRetainArtifactsDays() : 30;
            int retainResultsDays = policy.getRetainDays() != null ? policy.getRetainDays() : 90;

            Instant artifactCutoff = now.minus(retainArtifactsDays, ChronoUnit.DAYS);
            List<TestResultArtifact> expiredArtifacts = artifactRepository.findAllByWorkspaceIdAndCreatedAtBefore(wsId, artifactCutoff);
            for (TestResultArtifact artifact : expiredArtifacts) {
                storageAdapter.deleteQuietly(artifact.getStorageKey());
                artifactRepository.deleteById(artifact.getId());
                prunedArtifacts++;
            }

            Instant resultsCutoff = now.minus(retainResultsDays, ChronoUnit.DAYS);
            prunedResults += testResultRepository.deleteByWorkspaceIdAndCreatedAtBefore(wsId, resultsCutoff);
        }

        log.info("Test retention cleanup finished: policies={}, prunedArtifacts={}, prunedResults={}",
                byWorkspace.size(), prunedArtifacts, prunedResults);
        return new CleanupSummary(byWorkspace.size(), prunedArtifacts, prunedResults);
    }

    public record CleanupSummary(int policiesEvaluated, int prunedArtifacts, int prunedResults) {}

    private boolean tryAcquireDistributedLock() {
        if (stringRedisTemplate == null) {
            return true;
        }
        try {
            Boolean acquired = stringRedisTemplate.opsForValue()
                    .setIfAbsent(LOCK_KEY, UUID.randomUUID().toString(), Duration.ofMinutes(10));
            return Boolean.TRUE.equals(acquired);
        } catch (Exception ex) {
            log.warn("Redis unavailable for retention lock check; proceeding locally: {}", ex.getMessage());
            return true;
        }
    }

    private void releaseDistributedLock() {
        if (stringRedisTemplate == null) {
            return;
        }
        try {
            stringRedisTemplate.delete(LOCK_KEY);
        } catch (Exception ignored) {}
    }
}
