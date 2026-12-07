package com.forgeai.sourcecontrol.application.service;

import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.repository.RepositoryRepository;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppClient;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppConfig;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubBranchMetadata;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubCommitMetadata;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "forgeai.github.commit-polling-enabled", havingValue = "true", matchIfMissing = true)
public class GitHubCommitPollingScheduler {

    private static final UUID QUARANTINE_ORG_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");
    private static final int MAX_MAP_ENTRIES = 10_000;
    static final String POLL_LOCK_KEY = "forgeai:lock:github:commit-poller";
    private static final DefaultRedisScript<Long> RELEASE_LOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class
    );

    private final RepositoryRepository repositoryRepository;
    private final RepositoryApplicationService repositoryApplicationService;
    private final GitHubAppClient gitHubAppClient;
    private final GitHubAppConfig gitHubAppConfig;
    private final ConcurrentHashMap<Long, String> forwardedWorkflowRunStates = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;

    @Value("${forgeai.github.commit-poll-batch-size:50}")
    private int pollBatchSize = 50;

    @Value("${forgeai.github.commit-poll-lock-ttl-seconds:25}")
    private long lockTtlSeconds = 25;

    @Autowired(required = false)
    private com.forgeai.sourcecontrol.infrastructure.messaging.WorkflowRunTestingServiceForwarder workflowRunTestingServiceForwarder;

    public void setRedisTemplate(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void setPollBatchSize(int pollBatchSize) {
        this.pollBatchSize = pollBatchSize;
    }

    public void setWorkflowRunTestingServiceForwarder(
            com.forgeai.sourcecontrol.infrastructure.messaging.WorkflowRunTestingServiceForwarder forwarder) {
        this.workflowRunTestingServiceForwarder = forwarder;
    }

    @Scheduled(
            fixedDelayString = "${forgeai.github.commit-poll-interval-ms:30000}",
            initialDelayString = "${forgeai.github.commit-poll-initial-delay-ms:15000}"
    )
    public void pollRecentCommits() {
        if (!gitHubAppConfig.isConfigured()) {
            return;
        }

        String lockToken = tryAcquirePollLock();
        if (redisTemplate != null && lockToken == null) {
            return;
        }

        try {
            int batchSize = Math.max(1, pollBatchSize);
            int page = 0;
            while (true) {
                List<Repository> repositories;
                try {
                    repositories = repositoryRepository.findPage(page, batchSize);
                } catch (Exception e) {
                    log.warn("[Poller] Failed to query repositories page {}: {}", page, e.getMessage());
                    break;
                }
                if (repositories == null || repositories.isEmpty()) {
                    break;
                }
                for (Repository repo : repositories) {
                    pollSingleRepository(repo);
                }
                if (repositories.size() < batchSize) {
                    break;
                }
                page++;
            }
        } finally {
            releasePollLock(lockToken);
        }
    }

    private String tryAcquirePollLock() {
        if (redisTemplate == null) {
            return null;
        }
        String candidateToken = UUID.randomUUID().toString();
        try {
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                    POLL_LOCK_KEY,
                    candidateToken,
                    Duration.ofSeconds(Math.max(5L, lockTtlSeconds))
            );
            if (!Boolean.TRUE.equals(acquired)) {
                log.debug("[Poller] Skipping commit poll cycle; another replica holds {}", POLL_LOCK_KEY);
                return null;
            }
            return candidateToken;
        } catch (Exception e) {
            log.warn("[Poller] Redis lock unavailable ({}); proceeding locally", e.getMessage());
            return "__LOCAL_FALLBACK__";
        }
    }

    private void releasePollLock(String lockToken) {
        if (redisTemplate == null || lockToken == null || "__LOCAL_FALLBACK__".equals(lockToken)) {
            return;
        }
        try {
            redisTemplate.execute(RELEASE_LOCK_SCRIPT, List.of(POLL_LOCK_KEY), lockToken);
        } catch (Exception e) {
            log.debug("[Poller] Failed to release distributed lock {}: {}", POLL_LOCK_KEY, e.getMessage());
        }
    }

    private void pollSingleRepository(Repository repo) {
        if (repo.getInstallationId() == null || repo.getInstallationId() <= 0 || QUARANTINE_ORG_ID.equals(repo.getOrganizationId())) {
            return;
        }

        try {
            List<GitHubBranchMetadata> branches = gitHubAppClient.listBranches(
                    repo.getInstallationId(),
                    repo.getFullName()
            );

            String latestSha = null;
            String targetBranch = null;

            if (branches != null && !branches.isEmpty()) {
                GitHubBranchMetadata trackedBranch = branches.stream()
                        .filter(b -> repo.getDefaultBranch() != null && repo.getDefaultBranch().equals(b.name()))
                        .findFirst()
                        .orElse(branches.get(0));

                if (!trackedBranch.commitSha().equals(repo.getLatestIndexedSha())
                        && !trackedBranch.commitSha().equals(repo.getLatestObservedSha())) {
                    latestSha = trackedBranch.commitSha();
                    targetBranch = trackedBranch.name();
                }
            } else {
                List<GitHubCommitMetadata> commits = gitHubAppClient.listCommits(
                        repo.getInstallationId(),
                        repo.getFullName(),
                        1
                );
                if (!commits.isEmpty()) {
                    String commitSha = commits.get(0).sha();
                    if (!commitSha.equals(repo.getLatestIndexedSha())
                            && !commitSha.equals(repo.getLatestObservedSha())) {
                        latestSha = commitSha;
                        targetBranch = repo.getDefaultBranch();
                    }
                }
            }

            if (latestSha != null && !latestSha.isBlank()) {
                log.info("[Poller] Auto-detected new commit {} on repository {} (branch: {}, previous indexed SHA: {}); triggering autonomous sync & analysis",
                        latestSha, repo.getFullName(), targetBranch, repo.getLatestIndexedSha());

                UUID orgId = repo.getOrganizationId();
                UUID wsId = repo.getWorkspaceId();
                repositoryApplicationService.reconcileRepository(orgId, wsId, repo.getId(), targetBranch);
            }
        } catch (Exception e) {
            log.warn("[Poller] Error polling repository {}: {}", repo.getFullName(), e.getMessage());
        }

        try {
            if (workflowRunTestingServiceForwarder != null) {
                List<GitHubAppClient.GitHubWorkflowRun> workflowRuns = gitHubAppClient.listWorkflowRuns(
                        repo.getInstallationId(),
                        repo.getFullName(),
                        5
                );
                for (var r : workflowRuns) {
                    String stateKey = (r.status() != null ? r.status() : "") + ":" + (r.conclusion() != null ? r.conclusion() : "");
                    if (stateKey.equals(forwardedWorkflowRunStates.get(r.id()))) {
                        continue;
                    }

                    String scope = repo.getScope() != null ? repo.getScope() :
                            (repo.getOrganizationId() != null ? "ORGANIZATION" : "PERSONAL");
                    UUID effectiveOrgId = "PERSONAL".equalsIgnoreCase(scope) ? null : repo.getOrganizationId();
                    var event = com.forgeai.sourcecontrol.domain.event.WorkflowRunReceivedEvent.builder()
                            .repositoryId(repo.getId())
                            .organizationId(effectiveOrgId)
                            .workspaceId(repo.getWorkspaceId())
                            .scope(scope)
                            .workflowRunId(r.id())
                            .workflowName(r.name())
                            .runNumber(r.runNumber())
                            .status(r.status())
                            .conclusion(r.conclusion())
                            .headBranch(r.headBranch())
                            .headSha(r.headSha())
                            .triggerEvent(r.event())
                            .runStartedAt(r.runStartedAt())
                            .completedAt(r.updatedAt())
                            .htmlUrl(r.htmlUrl())
                            .timestamp(java.time.Instant.now())
                            .build();
                    workflowRunTestingServiceForwarder.onEventEnvelope(
                            com.forgeai.sourcecontrol.domain.event.EventEnvelope.from(
                                    event, "poll-" + r.id(), "WorkflowRun", String.valueOf(r.id()))
                    );
                    if (forwardedWorkflowRunStates.size() > MAX_MAP_ENTRIES) {
                        forwardedWorkflowRunStates.clear();
                    }
                    forwardedWorkflowRunStates.put(r.id(), stateKey);
                }
            }
        } catch (Exception e) {
            log.warn("[Poller] Error polling workflow runs for repository {}: {}", repo.getFullName(), e.getMessage());
        }
    }
}
