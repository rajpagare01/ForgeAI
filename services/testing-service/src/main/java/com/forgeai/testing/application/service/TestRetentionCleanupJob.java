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
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Slf4j
@Component
@ConditionalOnProperty(name = "forgeai.testing.retention.enabled", havingValue = "true", matchIfMissing = true)
public class TestRetentionCleanupJob {

    private static final String LOCK_KEY = "forgeai:testing:retention:cleanup:lock";
    private static final String LOCAL_FALLBACK_TOKEN = "LOCAL_NO_REDIS";
    private static final DefaultRedisScript<Long> RELEASE_LOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class
    );

    private final TestRetentionPolicyRepository policyRepository;
    private final TestResultArtifactRepository artifactRepository;
    private final TestResultRepository testResultRepository;
    private final TestRunRepository testRunRepository;
    private final LocalTestArtifactStorageAdapter storageAdapter;
    private final StringRedisTemplate stringRedisTemplate;
    private final TransactionTemplate transactionTemplate;

    public TestRetentionCleanupJob(
            TestRetentionPolicyRepository policyRepository,
            TestResultArtifactRepository artifactRepository,
            TestResultRepository testResultRepository,
            TestRunRepository testRunRepository,
            LocalTestArtifactStorageAdapter storageAdapter,
            StringRedisTemplate stringRedisTemplate) {
        this(policyRepository, artifactRepository, testResultRepository, testRunRepository,
                storageAdapter, stringRedisTemplate, null);
    }

    @Autowired
    public TestRetentionCleanupJob(
            TestRetentionPolicyRepository policyRepository,
            TestResultArtifactRepository artifactRepository,
            TestResultRepository testResultRepository,
            TestRunRepository testRunRepository,
            LocalTestArtifactStorageAdapter storageAdapter,
            @Autowired(required = false) StringRedisTemplate stringRedisTemplate,
            @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.policyRepository = policyRepository;
        this.artifactRepository = artifactRepository;
        this.testResultRepository = testResultRepository;
        this.testRunRepository = testRunRepository;
        this.storageAdapter = storageAdapter;
        this.stringRedisTemplate = stringRedisTemplate;
        this.transactionTemplate = transactionTemplate;
    }

    @Scheduled(cron = "${forgeai.testing.retention.cron:0 15 2 * * *}")
    public void scheduledCleanup() {
        String lockToken = tryAcquireDistributedLock();
        if (lockToken == null) {
            log.debug("Skipping scheduled test retention cleanup; lock held by another replica");
            return;
        }
        try {
            runCleanupOnce();
        } finally {
            releaseDistributedLock(lockToken);
        }
    }

    public CleanupSummary runCleanupOnce() {
        Instant now = Instant.now();
        List<TestRetentionPolicy> policies = policyRepository.findAll();

        Map<UUID, TestRetentionPolicy> byWorkspace = new LinkedHashMap<>();
        if (policies != null) {
            for (TestRetentionPolicy p : policies) {
                if (p.getWorkspaceId() != null) {
                    byWorkspace.put(p.getWorkspaceId(), p);
                }
            }
        }

        // Also prune workspaces that have existing runs but no explicit policy row using 90d / 30d defaults
        List<UUID> distinctWorkspaces = testRunRepository.findDistinctWorkspaceIds();
        if (distinctWorkspaces != null) {
            for (UUID wsId : distinctWorkspaces) {
                if (wsId != null && !byWorkspace.containsKey(wsId)) {
                    byWorkspace.put(wsId, TestRetentionPolicy.builder()
                            .workspaceId(wsId)
                            .retainDays(90)
                            .retainArtifactsDays(30)
                            .build());
                }
            }
        }

        int prunedArtifacts = 0;
        int prunedResults = 0;

        for (TestRetentionPolicy policy : byWorkspace.values()) {
            WorkspaceCleanupCounts counts = transactionTemplate != null
                    ? transactionTemplate.execute(status -> pruneWorkspaceInTransaction(policy, now))
                    : pruneWorkspaceInTransaction(policy, now);
            if (counts != null) {
                prunedArtifacts += counts.prunedArtifacts();
                prunedResults += counts.prunedResults();
            }
        }

        log.info("Test retention cleanup finished: policies={}, prunedArtifacts={}, prunedResults={}",
                byWorkspace.size(), prunedArtifacts, prunedResults);
        return new CleanupSummary(byWorkspace.size(), prunedArtifacts, prunedResults);
    }

    private WorkspaceCleanupCounts pruneWorkspaceInTransaction(TestRetentionPolicy policy, Instant now) {
        UUID wsId = policy.getWorkspaceId();
        int retainArtifactsDays = policy.getRetainArtifactsDays() != null ? policy.getRetainArtifactsDays() : 30;
        int retainResultsDays = policy.getRetainDays() != null ? policy.getRetainDays() : 90;

        Instant artifactCutoff = now.minus(retainArtifactsDays, ChronoUnit.DAYS);
        List<TestResultArtifact> expiredArtifacts = artifactRepository.findAllByWorkspaceIdAndCreatedAtBefore(wsId, artifactCutoff);
        List<String> keysToDelete = new ArrayList<>();
        int prunedArtifacts = 0;

        if (expiredArtifacts != null) {
            for (TestResultArtifact artifact : expiredArtifacts) {
                if (artifact.getStorageKey() != null && !artifact.getStorageKey().isBlank()) {
                    keysToDelete.add(artifact.getStorageKey());
                }
                artifactRepository.deleteById(artifact.getId());
                prunedArtifacts++;
            }
        }

        Instant resultsCutoff = now.minus(retainResultsDays, ChronoUnit.DAYS);
        int prunedResults = testResultRepository.deleteByWorkspaceIdAndCreatedAtBefore(wsId, resultsCutoff);

        if (!keysToDelete.isEmpty()) {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                List<String> immutableKeys = List.copyOf(keysToDelete);
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        for (String key : immutableKeys) {
                            storageAdapter.deleteQuietly(key);
                        }
                    }
                });
            } else {
                for (String key : keysToDelete) {
                    storageAdapter.deleteQuietly(key);
                }
            }
        }

        return new WorkspaceCleanupCounts(prunedArtifacts, prunedResults);
    }

    private record WorkspaceCleanupCounts(int prunedArtifacts, int prunedResults) {}

    public record CleanupSummary(int policiesEvaluated, int prunedArtifacts, int prunedResults) {}

    String tryAcquireDistributedLock() {
        if (stringRedisTemplate == null) {
            return LOCAL_FALLBACK_TOKEN;
        }
        String token = UUID.randomUUID().toString();
        try {
            Boolean acquired = stringRedisTemplate.opsForValue()
                    .setIfAbsent(LOCK_KEY, token, Duration.ofMinutes(10));
            return Boolean.TRUE.equals(acquired) ? token : null;
        } catch (Exception ex) {
            log.warn("Redis unavailable for retention lock check; proceeding locally: {}", ex.getMessage());
            return LOCAL_FALLBACK_TOKEN;
        }
    }

    void releaseDistributedLock(String lockToken) {
        if (stringRedisTemplate == null || lockToken == null || lockToken.isBlank()
                || LOCAL_FALLBACK_TOKEN.equals(lockToken)) {
            return;
        }
        try {
            stringRedisTemplate.execute(RELEASE_LOCK_SCRIPT, List.of(LOCK_KEY), lockToken);
        } catch (Exception ex) {
            log.debug("Failed to release Redis lock for retention cleanup: {}", ex.getMessage());
        }
    }
}
