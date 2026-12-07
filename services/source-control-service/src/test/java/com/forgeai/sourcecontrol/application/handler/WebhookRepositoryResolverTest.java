package com.forgeai.sourcecontrol.application.handler;

import com.forgeai.sourcecontrol.domain.model.GitHubInstallation;
import com.forgeai.sourcecontrol.domain.model.InstallationStatus;
import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus;
import com.forgeai.sourcecontrol.domain.repository.GitHubInstallationRepository;
import com.forgeai.sourcecontrol.domain.repository.RepositoryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WebhookRepositoryResolverTest {

    @Test
    @DisplayName("Fixed lock stripes avoid unbounded map clear while preserving consistent striping")
    void lockStripingIsFixedAndBounded() {
        assertThat(WebhookRepositoryResolver.LOCK_STRIPE_COUNT).isEqualTo(256);
        assertThat(WebhookRepositoryResolver.lockForRepo(42L))
                .isSameAs(WebhookRepositoryResolver.lockForRepo(42L));

        Set<Integer> distinctLockIdentityHashes = new HashSet<>();
        for (long id = 0; id < 2048; id++) {
            Object lock = WebhookRepositoryResolver.lockForRepo(id);
            assertThat(lock).isNotNull();
            distinctLockIdentityHashes.add(System.identityHashCode(lock));
        }
        assertThat(distinctLockIdentityHashes.size())
                .isLessThanOrEqualTo(WebhookRepositoryResolver.LOCK_STRIPE_COUNT);
    }

    @Test
    @DisplayName("Concurrent resolveOrCreate for the same repo executes save once and returns persisted record")
    void concurrentResolveOrCreateExecutesSingleSave() throws Exception {
        long githubRepoId = 987654L;
        long installationId = 555001L;
        UUID orgId = UUID.randomUUID();
        UUID wsId = UUID.randomUUID();

        AtomicReference<Repository> stored = new AtomicReference<>();
        AtomicInteger saveCalls = new AtomicInteger(0);

        RepositoryRepository repositoryRepository = mock(RepositoryRepository.class);
        when(repositoryRepository.findByGithubRepoId(githubRepoId))
                .thenAnswer(inv -> Optional.ofNullable(stored.get()));
        when(repositoryRepository.save(any(Repository.class)))
                .thenAnswer(inv -> {
                    Repository incoming = inv.getArgument(0);
                    saveCalls.incrementAndGet();
                    Repository persisted = Repository.builder()
                            .id(incoming.getId() != null ? incoming.getId() : UUID.randomUUID())
                            .organizationId(incoming.getOrganizationId())
                            .workspaceId(incoming.getWorkspaceId())
                            .scope(incoming.getScope())
                            .githubRepoId(incoming.getGithubRepoId())
                            .installationId(incoming.getInstallationId())
                            .name(incoming.getName())
                            .fullName(incoming.getFullName())
                            .defaultBranch(incoming.getDefaultBranch())
                            .isPrivate(incoming.getIsPrivate())
                            .syncStatus(RepositorySyncStatus.PENDING)
                            .createdAt(Instant.now())
                            .updatedAt(Instant.now())
                            .build();
                    stored.compareAndSet(null, persisted);
                    return stored.get();
                });

        GitHubInstallationRepository installationRepository = mock(GitHubInstallationRepository.class);
        when(installationRepository.findByInstallationId(installationId))
                .thenReturn(Optional.of(GitHubInstallation.builder()
                        .installationId(installationId)
                        .organizationId(orgId)
                        .workspaceId(wsId)
                        .scope("ORGANIZATION")
                        .status(InstallationStatus.ACTIVE)
                        .build()));

        PlatformTransactionManager txManager = new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {}

            @Override
            public void rollback(TransactionStatus status) {}
        };

        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Callable<Repository>> tasks = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            tasks.add(() -> {
                assertThat(startGate.await(5, TimeUnit.SECONDS)).isTrue();
                return WebhookRepositoryResolver.resolveOrCreate(
                        repositoryRepository,
                        installationRepository,
                        txManager,
                        githubRepoId,
                        installationId,
                        "forgeai-core",
                        "acme/forgeai-core",
                        "main",
                        Boolean.TRUE,
                        "push"
                );
            });
        }

        List<Future<Repository>> futures = new ArrayList<>();
        for (Callable<Repository> task : tasks) {
            futures.add(pool.submit(task));
        }
        startGate.countDown();

        Set<UUID> resolvedIds = new HashSet<>();
        for (Future<Repository> future : futures) {
            Repository resolved = future.get(5, TimeUnit.SECONDS);
            assertThat(resolved).isNotNull();
            resolvedIds.add(resolved.getId());
        }
        pool.shutdownNow();

        assertThat(saveCalls.get()).isEqualTo(1);
        assertThat(resolvedIds).hasSize(1);
    }
}
