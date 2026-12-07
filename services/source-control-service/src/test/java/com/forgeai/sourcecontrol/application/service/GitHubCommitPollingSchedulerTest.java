package com.forgeai.sourcecontrol.application.service;

import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus;
import com.forgeai.sourcecontrol.domain.repository.RepositoryRepository;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppClient;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppConfig;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubBranchMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GitHubCommitPollingSchedulerTest {

    private static Repository repo(String fullName, long installationId, String indexedSha) {
        return Repository.builder()
                .id(UUID.randomUUID())
                .organizationId(UUID.randomUUID())
                .workspaceId(UUID.randomUUID())
                .scope("ORGANIZATION")
                .githubRepoId(installationId + 1000L)
                .installationId(installationId)
                .name(fullName.substring(fullName.indexOf('/') + 1))
                .fullName(fullName)
                .defaultBranch("main")
                .latestIndexedSha(indexedSha)
                .latestObservedSha(indexedSha)
                .syncStatus(RepositorySyncStatus.SYNCED)
                .build();
    }

    @Test
    @DisplayName("Polling skips cycle cleanly when another replica holds the Redis distributed lock")
    void pollRecentCommitsSkipsWhenDistributedLockHeld() {
        RepositoryRepository repositoryRepository = mock(RepositoryRepository.class);
        RepositoryApplicationService repositoryApplicationService = mock(RepositoryApplicationService.class);
        GitHubAppClient gitHubAppClient = mock(GitHubAppClient.class);
        GitHubAppConfig gitHubAppConfig = mock(GitHubAppConfig.class);
        when(gitHubAppConfig.isConfigured()).thenReturn(true);

        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(
                eq(GitHubCommitPollingScheduler.POLL_LOCK_KEY),
                anyString(),
                any(Duration.class)
        )).thenReturn(Boolean.FALSE);

        GitHubCommitPollingScheduler scheduler = new GitHubCommitPollingScheduler(
                repositoryRepository,
                repositoryApplicationService,
                gitHubAppClient,
                gitHubAppConfig
        );
        scheduler.setRedisTemplate(redisTemplate);

        scheduler.pollRecentCommits();

        verify(repositoryRepository, never()).findPage(anyInt(), anyInt());
        verify(repositoryRepository, never()).findAll();
        verify(redisTemplate, never()).execute(any(RedisScript.class), any(), any());
    }

    @Test
    @DisplayName("Polling acquires Redis lock, paginates repositories in bounded batches, and releases lock")
    void pollRecentCommitsAcquiresLockPaginatesAndReleases() {
        RepositoryRepository repositoryRepository = mock(RepositoryRepository.class);
        RepositoryApplicationService repositoryApplicationService = mock(RepositoryApplicationService.class);
        GitHubAppClient gitHubAppClient = mock(GitHubAppClient.class);
        GitHubAppConfig gitHubAppConfig = mock(GitHubAppConfig.class);
        when(gitHubAppConfig.isConfigured()).thenReturn(true);

        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(
                eq(GitHubCommitPollingScheduler.POLL_LOCK_KEY),
                anyString(),
                any(Duration.class)
        )).thenReturn(Boolean.TRUE);

        Repository r1 = repo("acme/repo-1", 101L, "old-sha-1");
        Repository r2 = repo("acme/repo-2", 102L, "old-sha-2");
        Repository r3 = repo("acme/repo-3", 103L, "old-sha-3");

        when(repositoryRepository.findPage(0, 2)).thenReturn(List.of(r1, r2));
        when(repositoryRepository.findPage(1, 2)).thenReturn(List.of(r3));

        when(gitHubAppClient.listBranches(101L, "acme/repo-1"))
                .thenReturn(List.of(new GitHubBranchMetadata("main", "new-sha-1", true)));
        when(gitHubAppClient.listBranches(102L, "acme/repo-2"))
                .thenReturn(List.of(new GitHubBranchMetadata("main", "new-sha-2", true)));
        when(gitHubAppClient.listBranches(103L, "acme/repo-3"))
                .thenReturn(List.of(new GitHubBranchMetadata("main", "new-sha-3", true)));

        GitHubCommitPollingScheduler scheduler = new GitHubCommitPollingScheduler(
                repositoryRepository,
                repositoryApplicationService,
                gitHubAppClient,
                gitHubAppConfig
        );
        scheduler.setRedisTemplate(redisTemplate);
        scheduler.setPollBatchSize(2);

        scheduler.pollRecentCommits();

        verify(repositoryRepository).findPage(0, 2);
        verify(repositoryRepository).findPage(1, 2);
        verify(repositoryRepository, never()).findAll();

        verify(repositoryApplicationService).reconcileRepository(r1.getOrganizationId(), r1.getWorkspaceId(), r1.getId(), "main");
        verify(repositoryApplicationService).reconcileRepository(r2.getOrganizationId(), r2.getWorkspaceId(), r2.getId(), "main");
        verify(repositoryApplicationService).reconcileRepository(r3.getOrganizationId(), r3.getWorkspaceId(), r3.getId(), "main");
        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of(GitHubCommitPollingScheduler.POLL_LOCK_KEY)), anyString());
    }
}
