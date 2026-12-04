package com.forgeai.sourcecontrol;

import com.forgeai.sourcecontrol.application.dto.BatchConnectRepositoryResult;
import com.forgeai.sourcecontrol.application.service.RepositoryApplicationService;
import com.forgeai.sourcecontrol.domain.exception.DuplicateResourceException;
import com.forgeai.sourcecontrol.domain.model.*;
import com.forgeai.sourcecontrol.domain.repository.*;
import com.forgeai.sourcecontrol.infrastructure.ai.AiServiceClient;
import com.forgeai.sourcecontrol.infrastructure.github.*;
import com.forgeai.sourcecontrol.infrastructure.outbox.OutboxService;
import com.forgeai.sourcecontrol.infrastructure.persistence.entity.WorkspaceJpaEntity;
import com.forgeai.sourcecontrol.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import com.forgeai.sourcecontrol.infrastructure.security.TenantContext;
import com.forgeai.sourcecontrol.presentation.controller.RepositoryController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RepositoryWorkflowAndSyncRegressionTest {

    static class InMemoryRepositoryStore implements RepositoryRepository {
        final Map<UUID, Repository> byId = new LinkedHashMap<>();

        private static Repository copyOf(Repository r) {
            return Repository.builder()
                    .id(r.getId())
                    .organizationId(r.getOrganizationId())
                    .workspaceId(r.getWorkspaceId())
                    .scope(r.getScope())
                    .githubRepoId(r.getGithubRepoId())
                    .installationId(r.getInstallationId())
                    .name(r.getName())
                    .fullName(r.getFullName())
                    .defaultBranch(r.getDefaultBranch())
                    .isPrivate(r.getIsPrivate())
                    .latestObservedSha(r.getLatestObservedSha())
                    .latestIndexedSha(r.getLatestIndexedSha())
                    .syncStatus(r.getSyncStatus())
                    .lastSyncedAt(r.getLastSyncedAt())
                    .lastError(r.getLastError())
                    .lastDeliveryId(r.getLastDeliveryId())
                    .createdAt(r.getCreatedAt())
                    .updatedAt(r.getUpdatedAt())
                    .build();
        }

        @Override
        public Repository save(Repository repository) {
            if (repository.getId() == null) {
                repository.setId(UUID.randomUUID());
            }
            Repository stored = copyOf(repository);
            byId.put(stored.getId(), stored);
            return copyOf(stored);
        }

        @Override
        public Optional<Repository> findById(UUID id) {
            return Optional.ofNullable(byId.get(id)).map(InMemoryRepositoryStore::copyOf);
        }

        @Override
        public Optional<Repository> findByIdAndOrganizationId(UUID id, UUID organizationId) {
            return findById(id).filter(r -> Objects.equals(organizationId, r.getOrganizationId()));
        }

        @Override
        public Optional<Repository> findByIdAndWorkspaceId(UUID id, UUID workspaceId) {
            return findById(id).filter(r -> Objects.equals(workspaceId, r.getWorkspaceId()));
        }

        @Override
        public Optional<Repository> findByGithubRepoId(Long githubRepoId) {
            return byId.values().stream()
                    .filter(r -> Objects.equals(githubRepoId, r.getGithubRepoId()))
                    .map(InMemoryRepositoryStore::copyOf)
                    .findFirst();
        }

        @Override
        public List<Repository> findAllByOrganizationId(UUID organizationId) {
            return byId.values().stream()
                    .filter(r -> Objects.equals(organizationId, r.getOrganizationId()))
                    .map(InMemoryRepositoryStore::copyOf)
                    .toList();
        }

        @Override
        public List<Repository> findAllByWorkspaceId(UUID workspaceId) {
            return byId.values().stream()
                    .filter(r -> Objects.equals(workspaceId, r.getWorkspaceId()))
                    .map(InMemoryRepositoryStore::copyOf)
                    .toList();
        }

        @Override
        public List<Repository> findAllByInstallationId(Long installationId) {
            return byId.values().stream()
                    .filter(r -> Objects.equals(installationId, r.getInstallationId()))
                    .map(InMemoryRepositoryStore::copyOf)
                    .toList();
        }

        @Override
        public List<Repository> findAll() {
            return byId.values().stream().map(InMemoryRepositoryStore::copyOf).toList();
        }

        @Override
        public void deleteById(UUID id) {
            byId.remove(id);
        }
    }

    static class InMemoryInstallationStore implements GitHubInstallationRepository {
        final Map<Long, GitHubInstallation> byInstallationId = new HashMap<>();

        @Override
        public GitHubInstallation save(GitHubInstallation installation) {
            byInstallationId.put(installation.getInstallationId(), installation);
            return installation;
        }

        @Override
        public Optional<GitHubInstallation> findByInstallationId(Long installationId) {
            return Optional.ofNullable(byInstallationId.get(installationId));
        }

        @Override
        public Optional<GitHubInstallation> findByOrganizationId(UUID organizationId) {
            return byInstallationId.values().stream()
                    .filter(i -> Objects.equals(organizationId, i.getOrganizationId()))
                    .findFirst();
        }

        @Override
        public Optional<GitHubInstallation> findByWorkspaceId(UUID workspaceId) {
            return byInstallationId.values().stream()
                    .filter(i -> Objects.equals(workspaceId, i.getWorkspaceId()))
                    .findFirst();
        }

        @Override
        public List<GitHubInstallation> findAll() {
            return new ArrayList<>(byInstallationId.values());
        }

        @Override
        public Optional<GitHubInstallation> findByAccountId(Long accountId) {
            return byInstallationId.values().stream()
                    .filter(i -> Objects.equals(accountId, i.getAccountId()))
                    .findFirst();
        }

        @Override
        public List<GitHubInstallation> findByAccountLogin(String accountLogin) {
            return byInstallationId.values().stream()
                    .filter(i -> accountLogin != null && accountLogin.equalsIgnoreCase(i.getAccountLogin()))
                    .toList();
        }

        @Override
        public List<GitHubInstallation> findByClaimedByUserId(UUID claimedByUserId) {
            return byInstallationId.values().stream()
                    .filter(i -> Objects.equals(claimedByUserId, i.getClaimedByUserId()))
                    .toList();
        }
    }

    @Mock
    private PullRequestRepository pullRequestRepository;

    @Mock
    private CommitRepository commitRepository;

    @Mock
    private OutboxService outboxService;

    @Mock
    private GitHubAppClient gitHubAppClient;

    @Mock
    private SpringDataWorkspaceRepository workspaceRepository;

    private InMemoryRepositoryStore repositoryStore;
    private InMemoryInstallationStore installationStore;
    private GitHubAppConfig gitHubAppConfig;
    private RepositoryApplicationService service;
    private RepositoryController controller;

    private final UUID USER_A = UUID.randomUUID();
    private final UUID USER_B = UUID.randomUUID();
    private final UUID WS_PERSONAL_A = UUID.randomUUID();
    private final UUID WS_PERSONAL_B = UUID.randomUUID();
    private final UUID ORG_A = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        repositoryStore = new InMemoryRepositoryStore();
        installationStore = new InMemoryInstallationStore();
        gitHubAppConfig = new GitHubAppConfig(9999L, generateRsaKey(), "webhook-secret");

        service = new RepositoryApplicationService(
                repositoryStore,
                installationStore,
                pullRequestRepository,
                commitRepository,
                outboxService,
                gitHubAppClient,
                gitHubAppConfig
        );
        service.setWorkspaceRepository(workspaceRepository);
        controller = new RepositoryController(service);

        lenient().when(commitRepository.save(any(Commit.class))).thenAnswer(inv -> {
            Commit c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId(UUID.randomUUID());
            }
            return c;
        });

        lenient().when(workspaceRepository.findById(WS_PERSONAL_A)).thenReturn(Optional.of(
                WorkspaceJpaEntity.builder()
                        .id(WS_PERSONAL_A)
                        .type("PERSONAL")
                        .ownerUserId(USER_A)
                        .organizationId(null)
                        .name("User A Personal")
                        .createdAt(Instant.now())
                        .updatedAt(Instant.now())
                        .build()));
        lenient().when(workspaceRepository.findById(WS_PERSONAL_B)).thenReturn(Optional.of(
                WorkspaceJpaEntity.builder()
                        .id(WS_PERSONAL_B)
                        .type("PERSONAL")
                        .ownerUserId(USER_B)
                        .organizationId(null)
                        .name("User B Personal")
                        .createdAt(Instant.now())
                        .updatedAt(Instant.now())
                        .build()));
        lenient().when(workspaceRepository.findById(ORG_A)).thenReturn(Optional.of(
                WorkspaceJpaEntity.builder()
                        .id(ORG_A)
                        .type("ORGANIZATION")
                        .ownerUserId(USER_A)
                        .organizationId(ORG_A)
                        .name("Org A")
                        .createdAt(Instant.now())
                        .updatedAt(Instant.now())
                        .build()));
        lenient().when(workspaceRepository.findByOwnerUserIdAndType(USER_A, "PERSONAL")).thenReturn(Optional.of(
                WorkspaceJpaEntity.builder()
                        .id(WS_PERSONAL_A)
                        .type("PERSONAL")
                        .ownerUserId(USER_A)
                        .organizationId(null)
                        .name("User A Personal")
                        .createdAt(Instant.now())
                        .updatedAt(Instant.now())
                        .build()));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("Bug 1: Personal workspace connect and immediate list agree on ownership and scope, including after reconnect")
    void personalWorkspaceConnectAndImmediateListAgreeIncludingReconnect() {
        long instId = 171260102L;
        installationStore.save(GitHubInstallation.builder()
                .installationId(instId)
                .scope("PERSONAL")
                .organizationId(null)
                .workspaceId(WS_PERSONAL_A)
                .claimedByUserId(USER_A)
                .accountLogin("rajpagare01")
                .accountType("User")
                .status(InstallationStatus.ACTIVE)
                .build());

        GitHubRepositoryMetadata meta = new GitHubRepositoryMetadata(
                1282456120L, instId, "ForgeAI", "rajpagare01/ForgeAI", false, "main", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/ForgeAI")).thenReturn(meta);
        when(gitHubAppClient.listCommits(instId, "rajpagare01/ForgeAI", "main", 30)).thenReturn(List.of());
        when(gitHubAppClient.listPullRequests(instId, "rajpagare01/ForgeAI")).thenReturn(List.of());
        when(gitHubAppClient.listBranches(instId, "rajpagare01/ForgeAI")).thenReturn(List.of());
        when(gitHubAppClient.listCommits(instId, "rajpagare01/ForgeAI", "main", 1)).thenReturn(List.of());

        TenantContext.setUserId(USER_A);
        TenantContext.setWorkspaceId(WS_PERSONAL_A);
        TenantContext.setWorkspaceScope("PERSONAL");

        Repository firstConnect = service.connectRepository(null, WS_PERSONAL_A, "rajpagare01/ForgeAI", USER_A);
        assertThat(firstConnect.getId()).isNotNull();
        assertThat(firstConnect.getScope()).isEqualTo("PERSONAL");
        assertThat(firstConnect.getOrganizationId()).isNull();
        assertThat(firstConnect.getWorkspaceId()).isEqualTo(WS_PERSONAL_A);

        List<Repository> afterConnect = service.listRepositories(null, WS_PERSONAL_A, USER_A);
        assertThat(afterConnect).hasSize(1);
        assertThat(afterConnect.get(0).getId()).isEqualTo(firstConnect.getId());

        // Even if called with workspace ID in org slot on a PERSONAL workspace or omitted workspace ID:
        Repository reconnectByUserContext = service.connectRepository(WS_PERSONAL_A, WS_PERSONAL_A, "rajpagare01/ForgeAI", USER_A);
        assertThat(reconnectByUserContext.getId()).isEqualTo(firstConnect.getId());
        assertThat(reconnectByUserContext.getScope()).isEqualTo("PERSONAL");
        assertThat(reconnectByUserContext.getOrganizationId()).isNull();
        assertThat(reconnectByUserContext.getWorkspaceId()).isEqualTo(WS_PERSONAL_A);

        List<Repository> afterReconnect = service.listRepositories(null, WS_PERSONAL_A, USER_A);
        assertThat(afterReconnect).extracting(Repository::getId).containsExactly(firstConnect.getId());

        // Resolved purely via authenticated USER_A with null org/workspace IDs:
        List<Repository> resolvedByCaller = service.listRepositories(null, null, USER_A);
        assertThat(resolvedByCaller).extracting(Repository::getId).containsExactly(firstConnect.getId());
    }

    @Test
    @DisplayName("Bug 1: Organization workspaces connect, reconnect idempotently, and reject cross-workspace access")
    void organizationWorkspaceAndDeniedCrossWorkspaceAccess() {
        long orgInstId = 202020L;
        installationStore.save(GitHubInstallation.builder()
                .installationId(orgInstId)
                .scope("ORGANIZATION")
                .organizationId(ORG_A)
                .workspaceId(ORG_A)
                .claimedByUserId(USER_A)
                .accountLogin("forgeai-org")
                .accountType("Organization")
                .status(InstallationStatus.ACTIVE)
                .build());

        long personalBInstId = 303030L;
        installationStore.save(GitHubInstallation.builder()
                .installationId(personalBInstId)
                .scope("PERSONAL")
                .organizationId(null)
                .workspaceId(WS_PERSONAL_B)
                .claimedByUserId(USER_B)
                .accountLogin("bob")
                .accountType("User")
                .status(InstallationStatus.ACTIVE)
                .build());

        GitHubRepositoryMetadata orgRepoMeta = new GitHubRepositoryMetadata(
                9001L, orgInstId, "core-engine", "forgeai-org/core-engine", true, "main", "forgeai-org");
        when(gitHubAppClient.getVerifiedRepository(orgInstId, "forgeai-org/core-engine")).thenReturn(orgRepoMeta);
        when(gitHubAppClient.getVerifiedRepository(personalBInstId, "forgeai-org/core-engine")).thenReturn(orgRepoMeta);
        when(gitHubAppClient.listCommits(orgInstId, "forgeai-org/core-engine", "main", 30)).thenReturn(List.of());
        when(gitHubAppClient.listPullRequests(orgInstId, "forgeai-org/core-engine")).thenReturn(List.of());
        when(gitHubAppClient.listBranches(orgInstId, "forgeai-org/core-engine")).thenReturn(List.of());
        when(gitHubAppClient.listCommits(orgInstId, "forgeai-org/core-engine", "main", 1)).thenReturn(List.of());

        Repository connectedOrg = service.connectRepository(ORG_A, null, "forgeai-org/core-engine", USER_A);
        assertThat(connectedOrg.getScope()).isEqualTo("ORGANIZATION");
        assertThat(connectedOrg.getOrganizationId()).isEqualTo(ORG_A);
        assertThat(connectedOrg.getWorkspaceId()).isEqualTo(ORG_A);

        List<Repository> orgList = service.listRepositories(ORG_A, null, USER_A);
        assertThat(orgList).extracting(Repository::getId).containsExactly(connectedOrg.getId());

        // Cross-user attempt against WS_PERSONAL_A is denied
        assertThatThrownBy(() -> service.listRepositories(null, WS_PERSONAL_A, USER_B))
                .isInstanceOf(GitHubAccessDeniedException.class);
        assertThatThrownBy(() -> service.connectRepository(null, WS_PERSONAL_A, "forgeai-org/core-engine", USER_B))
                .isInstanceOf(GitHubAccessDeniedException.class);

        // Cross-workspace attempt from WS_PERSONAL_B against already-connected Org repo is denied
        assertThatThrownBy(() -> service.connectRepository(null, WS_PERSONAL_B, "forgeai-org/core-engine", USER_B))
                .isInstanceOf(DuplicateResourceException.class);
        assertThat(service.listRepositories(null, WS_PERSONAL_B, USER_B)).isEmpty();
    }

    @Test
    @DisplayName("Bug 1: Controller connect and batch-connect enforce authenticated workspace context and agree with list")
    void controllerConnectAndBatchConnectEnforceWorkspaceIsolation() {
        long instId = 445566L;
        installationStore.save(GitHubInstallation.builder()
                .installationId(instId)
                .scope("PERSONAL")
                .organizationId(null)
                .workspaceId(WS_PERSONAL_A)
                .claimedByUserId(USER_A)
                .accountLogin("rajpagare01")
                .accountType("User")
                .status(InstallationStatus.ACTIVE)
                .build());

        GitHubRepositoryMetadata meta = new GitHubRepositoryMetadata(
                555111L, instId, "ForgeAI", "rajpagare01/ForgeAI", false, "main", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/ForgeAI")).thenReturn(meta);
        when(gitHubAppClient.listCommits(instId, "rajpagare01/ForgeAI", "main", 30)).thenReturn(List.of());
        when(gitHubAppClient.listPullRequests(instId, "rajpagare01/ForgeAI")).thenReturn(List.of());
        when(gitHubAppClient.listBranches(instId, "rajpagare01/ForgeAI")).thenReturn(List.of());
        when(gitHubAppClient.listCommits(instId, "rajpagare01/ForgeAI", "main", 1)).thenReturn(List.of());

        TenantContext.setUserId(USER_A);
        TenantContext.setWorkspaceId(WS_PERSONAL_A);
        TenantContext.setWorkspaceScope("PERSONAL");

        // Spoofed workspaceId in connect or batch-connect must be denied
        assertThatThrownBy(() -> controller.connectRepository(
                new RepositoryController.ConnectRepositoryRequest("rajpagare01/ForgeAI", WS_PERSONAL_B)))
                .isInstanceOf(GitHubAccessDeniedException.class);
        assertThatThrownBy(() -> controller.batchConnectRepositories(
                new RepositoryController.BatchConnectRequest(List.of("rajpagare01/ForgeAI"), WS_PERSONAL_B)))
                .isInstanceOf(GitHubAccessDeniedException.class);

        // Batch-connect in WS_PERSONAL_A persists and appears immediately in controller list
        ResponseEntity<List<BatchConnectRepositoryResult>> batchRes = controller.batchConnectRepositories(
                new RepositoryController.BatchConnectRequest(List.of("rajpagare01/ForgeAI"), WS_PERSONAL_A));
        assertThat(batchRes.getBody()).hasSize(1);
        BatchConnectRepositoryResult connectedItem = batchRes.getBody().get(0);
        assertThat(connectedItem.connected()).isTrue();
        assertThat(connectedItem.outcome()).isEqualTo("CONNECTED_SYNCED");
        assertThat(connectedItem.syncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        UUID connectedId = connectedItem.id();

        ResponseEntity<List<Repository>> listRes = controller.listRepositories(WS_PERSONAL_A);
        assertThat(listRes.getBody()).extracting(Repository::getId).containsExactly(connectedId);
    }

    @Test
    @DisplayName("Bug 3: Failed initial sync preserves repository link with FAILED/PENDING status and retry does not duplicate")
    void initialSyncFailurePreservesLinkAndRetryIsIdempotent() {
        long instId = 987654L;
        installationStore.save(GitHubInstallation.builder()
                .installationId(instId)
                .scope("PERSONAL")
                .organizationId(null)
                .workspaceId(WS_PERSONAL_A)
                .claimedByUserId(USER_A)
                .accountLogin("rajpagare01")
                .accountType("User")
                .status(InstallationStatus.ACTIVE)
                .build());

        GitHubRepositoryMetadata emptyMeta = new GitHubRepositoryMetadata(
                777001L, instId, "Bank-managment-system", "rajpagare01/Bank-managment-system", false, "main", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/Bank-managment-system")).thenReturn(emptyMeta);

        // First attempt: initial commit sync fails with 409 Git Repository is empty
        when(gitHubAppClient.listCommits(instId, "rajpagare01/Bank-managment-system", "main", 30))
                .thenThrow(new GitHubApiException("GitHub API error HTTP 409: Git Repository is empty."));

        Repository failedConnect = service.connectRepository(null, WS_PERSONAL_A, "rajpagare01/Bank-managment-system", USER_A);
        assertThat(failedConnect.getId()).isNotNull();
        assertThat(failedConnect.getSyncStatus()).isEqualTo(RepositorySyncStatus.FAILED);
        assertThat(failedConnect.getSyncOutcome()).isEqualTo("FAILED");
        assertThat(failedConnect.getLastError()).contains("Git Repository is empty");

        // Repository link is preserved in workspace list
        List<Repository> afterFailList = service.listRepositories(null, WS_PERSONAL_A, USER_A);
        assertThat(afterFailList).hasSize(1);
        assertThat(afterFailList.get(0).getId()).isEqualTo(failedConnect.getId());
        assertThat(afterFailList.get(0).getSyncStatus()).isEqualTo(RepositorySyncStatus.FAILED);

        // Retry after repo has commits: initial sync now succeeds with real branch & commit SHA without duplicating the repo
        String headSha = "deadbeef1234567890abcdef1234567890abcdef";
        GitHubCommitMetadata initialCommit = new GitHubCommitMetadata(
                headSha, "Initial commit", "Raj", "raj@example.com", Instant.parse("2026-11-15T10:00:00Z"));
        GitHubBranchMetadata mainBranch = new GitHubBranchMetadata("main", headSha, true);

        reset(gitHubAppClient);
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/Bank-managment-system")).thenReturn(emptyMeta);
        when(gitHubAppClient.listCommits(instId, "rajpagare01/Bank-managment-system", "main", 30))
                .thenReturn(List.of(initialCommit));
        when(gitHubAppClient.listPullRequests(instId, "rajpagare01/Bank-managment-system")).thenReturn(List.of());
        when(gitHubAppClient.listBranches(instId, "rajpagare01/Bank-managment-system"))
                .thenReturn(List.of(mainBranch));

        Repository retriedConnect = service.connectRepository(null, WS_PERSONAL_A, "rajpagare01/Bank-managment-system", USER_A);
        assertThat(retriedConnect.getId()).isEqualTo(failedConnect.getId());
        assertThat(retriedConnect.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(retriedConnect.getSyncOutcome()).isEqualTo("COMPLETED");
        assertThat(retriedConnect.getLatestObservedSha()).isEqualTo(headSha);
        assertThat(retriedConnect.getLatestIndexedSha()).isEqualTo(headSha);
        assertThat(retriedConnect.getLastSyncedAt()).isNotNull();
        assertThat(retriedConnect.getLastError()).isNull();

        Repository persistedRetried = repositoryStore.findById(failedConnect.getId()).orElseThrow();
        assertThat(persistedRetried.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(persistedRetried.getLatestObservedSha()).isEqualTo(headSha);
        assertThat(persistedRetried.getLatestIndexedSha()).isEqualTo(headSha);
        assertThat(persistedRetried.getLastSyncedAt()).isEqualTo(retriedConnect.getLastSyncedAt());
        assertThat(persistedRetried.getLastError()).isNull();

        List<Repository> afterRetryList = service.listRepositories(null, WS_PERSONAL_A, USER_A);
        assertThat(afterRetryList).extracting(Repository::getId).containsExactly(failedConnect.getId());

        // Rate-limited second repository preserves link in PENDING state
        GitHubRepositoryMetadata rateMeta = new GitHubRepositoryMetadata(
                777002L, instId, "rate-repo", "rajpagare01/rate-repo", false, "main", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/rate-repo")).thenReturn(rateMeta);
        when(gitHubAppClient.listCommits(instId, "rajpagare01/rate-repo", "main", 30))
                .thenThrow(new GitHubRateLimitException("Secondary rate limit hit", 60L, 0, Instant.now().getEpochSecond() + 60));

        Repository pendingConnect = service.connectRepository(null, WS_PERSONAL_A, "rajpagare01/rate-repo", USER_A);
        assertThat(pendingConnect.getSyncStatus()).isEqualTo(RepositorySyncStatus.PENDING);
        assertThat(pendingConnect.getSyncOutcome()).isEqualTo("PENDING");
        assertThat(pendingConnect.getLastError()).contains("rate limit");
    }

    @Test
    @DisplayName("Follow-up Bug 1: Failed or rate-limited HEAD lookup never produces SYNCED and preserves previous SHA/timestamps")
    void reconcileHeadLookupFailuresAndRateLimitsDoNotMarkSynced() {
        long instId = 654321L;
        installationStore.save(GitHubInstallation.builder()
                .installationId(instId)
                .scope("PERSONAL")
                .organizationId(null)
                .workspaceId(WS_PERSONAL_A)
                .claimedByUserId(USER_A)
                .accountLogin("rajpagare01")
                .accountType("User")
                .status(InstallationStatus.ACTIVE)
                .build());

        // Case A: Repository has no cached SHA and no prior lastSyncedAt; earlier sync steps succeed, HEAD lookup fails
        Repository noCacheRepo = repositoryStore.save(Repository.builder()
                .workspaceId(WS_PERSONAL_A)
                .scope("PERSONAL")
                .githubRepoId(888101L)
                .installationId(instId)
                .name("no-cache")
                .fullName("rajpagare01/no-cache")
                .defaultBranch("main")
                .isPrivate(false)
                .syncStatus(RepositorySyncStatus.FAILED)
                .lastError("Previous sync failed")
                .build());

        GitHubRepositoryMetadata noCacheMeta = new GitHubRepositoryMetadata(
                888101L, instId, "no-cache", "rajpagare01/no-cache", false, "main", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/no-cache")).thenReturn(noCacheMeta);

        String fetchedSha = "abc123def456abc123def456abc123def456abc1";
        when(gitHubAppClient.listCommits(instId, "rajpagare01/no-cache", "main", 30))
                .thenReturn(List.of(new GitHubCommitMetadata(
                        fetchedSha, "Commit ok", "Raj", "raj@example.com", Instant.parse("2026-11-12T08:00:00Z"))));
        when(gitHubAppClient.listPullRequests(instId, "rajpagare01/no-cache")).thenReturn(List.of());
        when(gitHubAppClient.listBranches(instId, "rajpagare01/no-cache"))
                .thenThrow(new GitHubApiException("GitHub API 502 Bad Gateway while listing branches"));

        assertThat(service.syncCommits(null, WS_PERSONAL_A, noCacheRepo.getId(), "main")).hasSize(1);
        assertThat(service.syncPullRequests(null, WS_PERSONAL_A, noCacheRepo.getId())).isEmpty();

        RepositorySyncStatusDTO noCacheStatus = service.reconcileRepository(null, WS_PERSONAL_A, noCacheRepo.getId(), "main");
        assertThat(noCacheStatus.getSyncStatus()).isEqualTo(RepositorySyncStatus.FAILED);
        assertThat(noCacheStatus.getLastError()).contains("502 Bad Gateway");
        assertThat(noCacheStatus.getLastSyncedAt()).isNull();
        assertThat(noCacheStatus.getLatestIndexedSha()).isNull();
        assertThat(noCacheStatus.getLatestObservedSha()).isNull();

        Repository persistedNoCache = repositoryStore.findById(noCacheRepo.getId()).orElseThrow();
        assertThat(persistedNoCache.getSyncStatus()).isEqualTo(RepositorySyncStatus.FAILED);
        assertThat(persistedNoCache.getLastError()).contains("502 Bad Gateway");
        assertThat(persistedNoCache.getLastSyncedAt()).isNull();
        assertThat(persistedNoCache.getLatestIndexedSha()).isNull();
        assertThat(persistedNoCache.getLatestObservedSha()).isNull();

        // Case B: Repository has cached SHA + prior lastSyncedAt; earlier sync steps succeed, HEAD lookup fails -> FAILED & cached values preserved
        String cachedSha = "9999888877776666555544443333222211110000";
        Instant priorSyncedAt = Instant.parse("2026-11-10T09:30:00Z");
        Repository cachedRepo = repositoryStore.save(Repository.builder()
                .workspaceId(WS_PERSONAL_A)
                .scope("PERSONAL")
                .githubRepoId(888102L)
                .installationId(instId)
                .name("with-cache")
                .fullName("rajpagare01/with-cache")
                .defaultBranch("main")
                .isPrivate(false)
                .latestObservedSha(cachedSha)
                .latestIndexedSha(cachedSha)
                .lastSyncedAt(priorSyncedAt)
                .syncStatus(RepositorySyncStatus.SYNCED)
                .build());

        GitHubRepositoryMetadata cachedMeta = new GitHubRepositoryMetadata(
                888102L, instId, "with-cache", "rajpagare01/with-cache", false, "main", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/with-cache")).thenReturn(cachedMeta);

        when(gitHubAppClient.listCommits(instId, "rajpagare01/with-cache", "main", 30))
                .thenReturn(List.of(new GitHubCommitMetadata(
                        cachedSha, "Prior commit", "Raj", "raj@example.com", priorSyncedAt)));
        when(gitHubAppClient.listPullRequests(instId, "rajpagare01/with-cache")).thenReturn(List.of());
        when(gitHubAppClient.listBranches(instId, "rajpagare01/with-cache"))
                .thenThrow(new GitHubAccessDeniedException("GitHub API 403 Forbidden"));

        assertThat(service.syncCommits(null, WS_PERSONAL_A, cachedRepo.getId(), "main")).hasSize(1);
        assertThat(service.syncPullRequests(null, WS_PERSONAL_A, cachedRepo.getId())).isEmpty();

        RepositorySyncStatusDTO cachedFailStatus = service.reconcileRepository(null, WS_PERSONAL_A, cachedRepo.getId(), "main");
        assertThat(cachedFailStatus.getSyncStatus()).isEqualTo(RepositorySyncStatus.FAILED);
        assertThat(cachedFailStatus.getLastError()).contains("403 Forbidden");
        assertThat(cachedFailStatus.getLastSyncedAt()).isEqualTo(priorSyncedAt);
        assertThat(cachedFailStatus.getLatestIndexedSha()).isEqualTo(cachedSha);
        assertThat(cachedFailStatus.getLatestObservedSha()).isEqualTo(cachedSha);

        Repository persistedCachedFail = repositoryStore.findById(cachedRepo.getId()).orElseThrow();
        assertThat(persistedCachedFail.getSyncStatus()).isEqualTo(RepositorySyncStatus.FAILED);
        assertThat(persistedCachedFail.getLastSyncedAt()).isEqualTo(priorSyncedAt);
        assertThat(persistedCachedFail.getLatestIndexedSha()).isEqualTo(cachedSha);
        assertThat(persistedCachedFail.getLatestObservedSha()).isEqualTo(cachedSha);
        assertThat(persistedCachedFail.getLastError()).contains("403 Forbidden");

        // Case C: Rate-limited HEAD lookup preserves link + cached SHA/timestamp and returns PENDING
        reset(gitHubAppClient);
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/with-cache")).thenReturn(cachedMeta);
        when(gitHubAppClient.listBranches(instId, "rajpagare01/with-cache"))
                .thenThrow(new GitHubRateLimitException("Rate limit exceeded for installation", 120L, 0,
                        Instant.now().getEpochSecond() + 120));

        RepositorySyncStatusDTO rateLimitedStatus = service.reconcileRepository(null, WS_PERSONAL_A, cachedRepo.getId(), "main");
        assertThat(rateLimitedStatus.getSyncStatus()).isEqualTo(RepositorySyncStatus.PENDING);
        assertThat(rateLimitedStatus.getLastError()).containsIgnoringCase("rate limit");
        assertThat(rateLimitedStatus.getLastSyncedAt()).isEqualTo(priorSyncedAt);
        assertThat(rateLimitedStatus.getLatestIndexedSha()).isEqualTo(cachedSha);

        Repository persistedRateLimited = repositoryStore.findById(cachedRepo.getId()).orElseThrow();
        assertThat(persistedRateLimited.getSyncStatus()).isEqualTo(RepositorySyncStatus.PENDING);
        assertThat(persistedRateLimited.getLastSyncedAt()).isEqualTo(priorSyncedAt);
        assertThat(persistedRateLimited.getLatestIndexedSha()).isEqualTo(cachedSha);
        assertThat(persistedRateLimited.getLastError()).containsIgnoringCase("rate limit");

        // Case D: Successful GitHub response confirming an empty repository (200 OK empty lists) is handled cleanly as SYNCED
        reset(gitHubAppClient);
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/no-cache")).thenReturn(noCacheMeta);
        when(gitHubAppClient.listBranches(instId, "rajpagare01/no-cache")).thenReturn(List.of());
        when(gitHubAppClient.listCommits(instId, "rajpagare01/no-cache", "main", 1)).thenReturn(List.of());

        RepositorySyncStatusDTO confirmedEmptyStatus = service.reconcileRepository(null, WS_PERSONAL_A, noCacheRepo.getId(), "main");
        assertThat(confirmedEmptyStatus.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(confirmedEmptyStatus.getLastError()).isNull();
        assertThat(confirmedEmptyStatus.getLastSyncedAt()).isNotNull();

        Repository persistedEmpty = repositoryStore.findById(noCacheRepo.getId()).orElseThrow();
        assertThat(persistedEmpty.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(persistedEmpty.getLastError()).isNull();
        assertThat(persistedEmpty.getLastSyncedAt()).isNotNull();
    }

    @Test
    @DisplayName("Follow-up Bug 3: Partial batch import returns identifiable per-repo outcomes, keeps successful links, and leaves conflicting owners intact")
    void partialBatchConnectPreservesSuccessfulLinkAndIdentifiesConflict() {
        long personalAInst = 515151L;
        long orgAInst = 616161L;

        installationStore.save(GitHubInstallation.builder()
                .installationId(personalAInst)
                .scope("PERSONAL")
                .organizationId(null)
                .workspaceId(WS_PERSONAL_A)
                .claimedByUserId(USER_A)
                .accountLogin("rajpagare01")
                .accountType("User")
                .status(InstallationStatus.ACTIVE)
                .build());
        installationStore.save(GitHubInstallation.builder()
                .installationId(orgAInst)
                .scope("ORGANIZATION")
                .organizationId(ORG_A)
                .workspaceId(ORG_A)
                .claimedByUserId(USER_A)
                .accountLogin("org-a")
                .accountType("Organization")
                .status(InstallationStatus.ACTIVE)
                .build());

        // Repo B is already owned by ORG_A
        GitHubRepositoryMetadata conflictMeta = new GitHubRepositoryMetadata(
                990002L, orgAInst, "repo-b", "rajpagare01/repo-b", false, "main", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(orgAInst, "rajpagare01/repo-b")).thenReturn(conflictMeta);
        when(gitHubAppClient.listCommits(orgAInst, "rajpagare01/repo-b", "main", 30)).thenReturn(List.of());
        when(gitHubAppClient.listPullRequests(orgAInst, "rajpagare01/repo-b")).thenReturn(List.of());
        when(gitHubAppClient.listBranches(orgAInst, "rajpagare01/repo-b")).thenReturn(List.of());
        when(gitHubAppClient.listCommits(orgAInst, "rajpagare01/repo-b", "main", 1)).thenReturn(List.of());

        Repository orgBOwnerRepo = service.connectRepository(ORG_A, null, "rajpagare01/repo-b", USER_A);
        assertThat(orgBOwnerRepo.getOrganizationId()).isEqualTo(ORG_A);
        assertThat(orgBOwnerRepo.getWorkspaceId()).isEqualTo(ORG_A);

        // Now switch authenticated context to USER_A's PERSONAL workspace
        TenantContext.setUserId(USER_A);
        TenantContext.setWorkspaceId(WS_PERSONAL_A);
        TenantContext.setWorkspaceScope("PERSONAL");

        String shaA = "feedface1234567890abcdef1234567890abcdef";
        GitHubRepositoryMetadata metaA = new GitHubRepositoryMetadata(
                990001L, personalAInst, "repo-a", "rajpagare01/repo-a", false, "main", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(personalAInst, "rajpagare01/repo-a")).thenReturn(metaA);
        when(gitHubAppClient.listCommits(personalAInst, "rajpagare01/repo-a", "main", 30))
                .thenReturn(List.of(new GitHubCommitMetadata(shaA, "Init A", "Raj", "raj@example.com", Instant.now())));
        when(gitHubAppClient.listPullRequests(personalAInst, "rajpagare01/repo-a")).thenReturn(List.of());
        when(gitHubAppClient.listBranches(personalAInst, "rajpagare01/repo-a"))
                .thenReturn(List.of(new GitHubBranchMetadata("main", shaA, true)));

        // Repo B also resolves under USER_A's personal installation, triggering DuplicateResourceException ownership conflict
        when(gitHubAppClient.getVerifiedRepository(personalAInst, "rajpagare01/repo-b")).thenReturn(conflictMeta);

        // Repo C connects cleanly in WS_PERSONAL_A, but initial sync fails (linked, sync failed)
        GitHubRepositoryMetadata metaC = new GitHubRepositoryMetadata(
                990003L, personalAInst, "repo-c", "rajpagare01/repo-c", false, "main", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(personalAInst, "rajpagare01/repo-c")).thenReturn(metaC);
        when(gitHubAppClient.listCommits(personalAInst, "rajpagare01/repo-c", "main", 30))
                .thenThrow(new GitHubApiException("GitHub API error HTTP 500 during commit sync"));

        ResponseEntity<List<BatchConnectRepositoryResult>> batchResponse = controller.batchConnectRepositories(
                new RepositoryController.BatchConnectRequest(
                        List.of("rajpagare01/repo-a", "rajpagare01/repo-b", "rajpagare01/repo-c"),
                        WS_PERSONAL_A));

        assertThat(batchResponse.getStatusCode().value()).isEqualTo(200);
        List<BatchConnectRepositoryResult> results = batchResponse.getBody();
        assertThat(results).hasSize(3);

        BatchConnectRepositoryResult resA = results.stream()
                .filter(r -> "rajpagare01/repo-a".equals(r.fullName()))
                .findFirst().orElseThrow();
        assertThat(resA.connected()).isTrue();
        assertThat(resA.outcome()).isEqualTo("CONNECTED_SYNCED");
        assertThat(resA.syncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(resA.id()).isNotNull();

        BatchConnectRepositoryResult resB = results.stream()
                .filter(r -> "rajpagare01/repo-b".equals(r.fullName()))
                .findFirst().orElseThrow();
        assertThat(resB.connected()).isFalse();
        assertThat(resB.outcome()).isEqualTo("REJECTED");
        assertThat(resB.httpStatus()).isEqualTo(409);
        assertThat(resB.syncOutcome()).isEqualTo("REJECTED");
        assertThat(resB.message()).contains("already connected to another organization or workspace");
        assertThat(resB.id()).isNull();

        BatchConnectRepositoryResult resC = results.stream()
                .filter(r -> "rajpagare01/repo-c".equals(r.fullName()))
                .findFirst().orElseThrow();
        assertThat(resC.connected()).isTrue();
        assertThat(resC.outcome()).isEqualTo("CONNECTED_SYNC_FAILED");
        assertThat(resC.syncStatus()).isEqualTo(RepositorySyncStatus.FAILED);
        assertThat(resC.id()).isNotNull();

        // Refreshing WS_PERSONAL_A list returns A and C (once each), NOT B
        ResponseEntity<List<Repository>> personalList = controller.listRepositories(WS_PERSONAL_A);
        assertThat(personalList.getBody()).extracting(Repository::getFullName)
                .containsExactly("rajpagare01/repo-a", "rajpagare01/repo-c");

        // B remains untouched in ORG_A
        Repository stillOrgB = repositoryStore.findById(orgBOwnerRepo.getId()).orElseThrow();
        assertThat(stillOrgB.getOrganizationId()).isEqualTo(ORG_A);
        assertThat(stillOrgB.getWorkspaceId()).isEqualTo(ORG_A);

        // Retrying batch with repo-a again does not duplicate repo-a
        ResponseEntity<List<BatchConnectRepositoryResult>> retryResponse = controller.batchConnectRepositories(
                new RepositoryController.BatchConnectRequest(
                        List.of("rajpagare01/repo-a", "rajpagare01/repo-b"),
                        WS_PERSONAL_A));
        assertThat(retryResponse.getBody()).hasSize(2);
        assertThat(retryResponse.getBody().get(0).id()).isEqualTo(resA.id());
        assertThat(retryResponse.getBody().get(1).outcome()).isEqualTo("REJECTED");

        ResponseEntity<List<Repository>> personalListAfterRetry = controller.listRepositories(WS_PERSONAL_A);
        assertThat(personalListAfterRetry.getBody()).extracting(Repository::getId)
                .containsExactly(resA.id(), resC.id());
    }

    @Test
    @DisplayName("Issue 1: Sync refreshes repository visibility (private <-> public) in place and preserves visibility on failure")
    void reconcileRefreshesVisibilityInPlaceAndPreservesValueOnFailure() {
        long instId = 717171L;
        installationStore.save(GitHubInstallation.builder()
                .installationId(instId)
                .scope("PERSONAL")
                .organizationId(null)
                .workspaceId(WS_PERSONAL_A)
                .claimedByUserId(USER_A)
                .accountLogin("rajpagare01")
                .accountType("User")
                .status(InstallationStatus.ACTIVE)
                .build());

        String sha = "cafebabe1234567890abcdef1234567890abcdef";
        GitHubRepositoryMetadata privateMeta = new GitHubRepositoryMetadata(
                1282456120L, instId, "ForgeAI", "rajpagare01/ForgeAI", true, "main", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/ForgeAI")).thenReturn(privateMeta);
        when(gitHubAppClient.listCommits(instId, "rajpagare01/ForgeAI", "main", 30))
                .thenReturn(List.of(new GitHubCommitMetadata(sha, "Initial", "Raj", "raj@example.com", Instant.now())));
        when(gitHubAppClient.listPullRequests(instId, "rajpagare01/ForgeAI")).thenReturn(List.of());
        when(gitHubAppClient.listBranches(instId, "rajpagare01/ForgeAI"))
                .thenReturn(List.of(new GitHubBranchMetadata("main", sha, true)));

        Repository connected = service.connectRepository(null, WS_PERSONAL_A, "rajpagare01/ForgeAI", USER_A);
        UUID originalId = connected.getId();
        assertThat(connected.getIsPrivate()).isTrue();

        // 1. Visibility flipped to PUBLIC on GitHub -> manual Sync refreshes the same row without disconnecting
        GitHubRepositoryMetadata publicMeta = new GitHubRepositoryMetadata(
                1282456120L, instId, "ForgeAI", "rajpagare01/ForgeAI", false, "main", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/ForgeAI")).thenReturn(publicMeta);

        RepositorySyncStatusDTO syncPublic = service.reconcileRepository(null, WS_PERSONAL_A, originalId, null);
        assertThat(syncPublic.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(syncPublic.getIsPrivate()).isFalse();

        Repository afterPublic = repositoryStore.findById(originalId).orElseThrow();
        assertThat(afterPublic.getId()).isEqualTo(originalId);
        assertThat(afterPublic.getGithubRepoId()).isEqualTo(1282456120L);
        assertThat(afterPublic.getIsPrivate()).isFalse();

        // 2. Visibility refresh fails (GitHub error) -> preserves last known visibility (false) and surfaces FAILED
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/ForgeAI"))
                .thenThrow(new GitHubApiException("GitHub API error HTTP 502 while verifying repository"));
        RepositorySyncStatusDTO failedRefresh = service.reconcileRepository(null, WS_PERSONAL_A, originalId, null);
        assertThat(failedRefresh.getSyncStatus()).isEqualTo(RepositorySyncStatus.FAILED);
        assertThat(failedRefresh.getIsPrivate()).isFalse();
        assertThat(failedRefresh.getLastError()).contains("visibility").contains("502");

        Repository afterFail = repositoryStore.findById(originalId).orElseThrow();
        assertThat(afterFail.getId()).isEqualTo(originalId);
        assertThat(afterFail.getIsPrivate()).isFalse();
        assertThat(afterFail.getSyncStatus()).isEqualTo(RepositorySyncStatus.FAILED);

        // 3. Visibility flipped back to PRIVATE on GitHub -> manual Sync updates public -> private
        GitHubRepositoryMetadata privateAgainMeta = new GitHubRepositoryMetadata(
                1282456120L, instId, "ForgeAI", "rajpagare01/ForgeAI", true, "main", "rajpagare01");
        doReturn(privateAgainMeta).when(gitHubAppClient).getVerifiedRepository(instId, "rajpagare01/ForgeAI");

        RepositorySyncStatusDTO syncPrivateAgain = service.reconcileRepository(null, WS_PERSONAL_A, originalId, null);
        assertThat(syncPrivateAgain.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(syncPrivateAgain.getIsPrivate()).isTrue();
        assertThat(repositoryStore.findById(originalId).orElseThrow().getIsPrivate()).isTrue();

        // 4. GitHub metadata returns mismatched GitHub repository ID -> reject update and preserve last known visibility & SHAs
        Instant syncedBeforeMismatch = repositoryStore.findById(originalId).orElseThrow().getLastSyncedAt();
        GitHubRepositoryMetadata mismatchedIdMeta = new GitHubRepositoryMetadata(
                9999999999L, instId, "ForgeAI", "rajpagare01/ForgeAI", false, "main", "other-owner");
        doReturn(mismatchedIdMeta).when(gitHubAppClient).getVerifiedRepository(instId, "rajpagare01/ForgeAI");

        RepositorySyncStatusDTO mismatchResult = service.reconcileRepository(null, WS_PERSONAL_A, originalId, null);
        assertThat(mismatchResult.getSyncStatus()).isEqualTo(RepositorySyncStatus.FAILED);
        assertThat(mismatchResult.getSyncOutcome()).isEqualTo("FAILED");
        assertThat(mismatchResult.getIsPrivate()).isTrue();
        assertThat(mismatchResult.getLastError()).contains("ID mismatch");

        Repository afterMismatch = repositoryStore.findById(originalId).orElseThrow();
        assertThat(afterMismatch.getGithubRepoId()).isEqualTo(1282456120L);
        assertThat(afterMismatch.getIsPrivate()).isTrue();
        assertThat(afterMismatch.getLastSyncedAt()).isEqualTo(syncedBeforeMismatch);
        assertThat(afterMismatch.getLatestIndexedSha()).isEqualTo(sha);
    }

    @Test
    @DisplayName("Issue 2: NOT_QUERIED never returns SYNCED and preserves SHAs/timestamps in both cached and uncached states")
    void notQueriedReconcileReturnsPendingAndPreservesCachedAndUncachedState() {
        String cachedSha = "4444555566667777888899990000111122223333";
        Instant priorSyncedAt = Instant.parse("2026-11-09T14:00:00Z");

        // Case 1: Missing installation ID (with cached SHA and without cached SHA)
        Repository cachedNoInst = repositoryStore.save(Repository.builder()
                .workspaceId(WS_PERSONAL_A)
                .scope("PERSONAL")
                .githubRepoId(991001L)
                .installationId(null)
                .name("no-inst-cached")
                .fullName("rajpagare01/no-inst-cached")
                .defaultBranch("main")
                .isPrivate(true)
                .latestObservedSha(cachedSha)
                .latestIndexedSha(cachedSha)
                .lastSyncedAt(priorSyncedAt)
                .syncStatus(RepositorySyncStatus.SYNCED)
                .build());

        RepositorySyncStatusDTO noInstCachedRes = service.reconcileRepository(null, WS_PERSONAL_A, cachedNoInst.getId(), null);
        assertThat(noInstCachedRes.getSyncStatus()).isEqualTo(RepositorySyncStatus.PENDING);
        assertThat(noInstCachedRes.getSyncOutcome()).isEqualTo("NOT_QUERIED");
        assertThat(noInstCachedRes.getLastError()).containsIgnoringCase("installation");
        assertThat(noInstCachedRes.getLastSyncedAt()).isEqualTo(priorSyncedAt);
        assertThat(noInstCachedRes.getLatestObservedSha()).isEqualTo(cachedSha);
        assertThat(noInstCachedRes.getLatestIndexedSha()).isEqualTo(cachedSha);

        Repository persistedCachedNoInst = repositoryStore.findById(cachedNoInst.getId()).orElseThrow();
        assertThat(persistedCachedNoInst.getSyncStatus()).isEqualTo(RepositorySyncStatus.PENDING);
        assertThat(persistedCachedNoInst.getLastSyncedAt()).isEqualTo(priorSyncedAt);
        assertThat(persistedCachedNoInst.getLatestObservedSha()).isEqualTo(cachedSha);
        assertThat(persistedCachedNoInst.getLatestIndexedSha()).isEqualTo(cachedSha);
        assertThat(persistedCachedNoInst.getIsPrivate()).isTrue();

        Repository noInstNoCache = repositoryStore.save(Repository.builder()
                .workspaceId(WS_PERSONAL_A)
                .scope("PERSONAL")
                .githubRepoId(991011L)
                .installationId(null)
                .name("no-inst-empty")
                .fullName("rajpagare01/no-inst-empty")
                .defaultBranch("main")
                .isPrivate(false)
                .syncStatus(RepositorySyncStatus.PENDING)
                .build());
        RepositorySyncStatusDTO noInstNoCacheRes = service.reconcileRepository(null, WS_PERSONAL_A, noInstNoCache.getId(), null);
        assertThat(noInstNoCacheRes.getSyncStatus()).isEqualTo(RepositorySyncStatus.PENDING);
        assertThat(noInstNoCacheRes.getSyncOutcome()).isEqualTo("NOT_QUERIED");
        assertThat(noInstNoCacheRes.getLastSyncedAt()).isNull();
        assertThat(noInstNoCacheRes.getLatestObservedSha()).isNull();
        assertThat(noInstNoCacheRes.getLatestIndexedSha()).isNull();

        // Case 2: Unconfigured GitHub App (both no-cache and cached-SHA with valid installationId)
        GitHubAppConfig unconfigured = new GitHubAppConfig(null, "", "");
        RepositoryApplicationService unconfiguredService = new RepositoryApplicationService(
                repositoryStore,
                installationStore,
                pullRequestRepository,
                commitRepository,
                outboxService,
                gitHubAppClient,
                unconfigured
        );
        unconfiguredService.setWorkspaceRepository(workspaceRepository);

        Repository noCacheUnconfigured = repositoryStore.save(Repository.builder()
                .workspaceId(WS_PERSONAL_A)
                .scope("PERSONAL")
                .githubRepoId(991002L)
                .installationId(555L)
                .name("unconf-no-cache")
                .fullName("rajpagare01/unconf-no-cache")
                .defaultBranch("main")
                .isPrivate(false)
                .syncStatus(RepositorySyncStatus.PENDING)
                .build());

        RepositorySyncStatusDTO unconfNoCacheRes = unconfiguredService.reconcileRepository(
                null, WS_PERSONAL_A, noCacheUnconfigured.getId(), null);
        assertThat(unconfNoCacheRes.getSyncStatus()).isEqualTo(RepositorySyncStatus.PENDING);
        assertThat(unconfNoCacheRes.getSyncOutcome()).isEqualTo("NOT_QUERIED");
        assertThat(unconfNoCacheRes.getLastError()).containsIgnoringCase("not configured");
        assertThat(unconfNoCacheRes.getLastSyncedAt()).isNull();
        assertThat(unconfNoCacheRes.getLatestObservedSha()).isNull();
        assertThat(unconfNoCacheRes.getLatestIndexedSha()).isNull();
        Repository persistedNoCacheUnconf = repositoryStore.findById(noCacheUnconfigured.getId()).orElseThrow();
        assertThat(persistedNoCacheUnconf.getSyncStatus()).isEqualTo(RepositorySyncStatus.PENDING);
        assertThat(persistedNoCacheUnconf.getLastSyncedAt()).isNull();

        Repository cachedWithInst = repositoryStore.save(Repository.builder()
                .workspaceId(WS_PERSONAL_A)
                .scope("PERSONAL")
                .githubRepoId(991003L)
                .installationId(555L)
                .name("unconf-cached")
                .fullName("rajpagare01/unconf-cached")
                .defaultBranch("main")
                .isPrivate(true)
                .latestObservedSha(cachedSha)
                .latestIndexedSha(cachedSha)
                .lastSyncedAt(priorSyncedAt)
                .syncStatus(RepositorySyncStatus.SYNCED)
                .build());

        RepositorySyncStatusDTO unconfCachedRes = unconfiguredService.reconcileRepository(
                null, WS_PERSONAL_A, cachedWithInst.getId(), null);
        assertThat(unconfCachedRes.getSyncStatus()).isEqualTo(RepositorySyncStatus.PENDING);
        assertThat(unconfCachedRes.getSyncOutcome()).isEqualTo("NOT_QUERIED");
        assertThat(unconfCachedRes.getLastError()).containsIgnoringCase("not configured");
        assertThat(unconfCachedRes.getLastSyncedAt()).isEqualTo(priorSyncedAt);
        assertThat(unconfCachedRes.getLatestObservedSha()).isEqualTo(cachedSha);
        assertThat(unconfCachedRes.getLatestIndexedSha()).isEqualTo(cachedSha);
        Repository persistedCachedUnconf = repositoryStore.findById(cachedWithInst.getId()).orElseThrow();
        assertThat(persistedCachedUnconf.getSyncStatus()).isEqualTo(RepositorySyncStatus.PENDING);
        assertThat(persistedCachedUnconf.getLastSyncedAt()).isEqualTo(priorSyncedAt);
        assertThat(persistedCachedUnconf.getLatestIndexedSha()).isEqualTo(cachedSha);
    }

    @Test
    @DisplayName("Issue 2: resolveRemoteHead matches Git branch names case-sensitively (Feature vs feature)")
    void reconcileMatchesBranchNameCaseSensitivelyRegardlessOfOrder() {
        long instId = 818181L;
        installationStore.save(GitHubInstallation.builder()
                .installationId(instId)
                .scope("PERSONAL")
                .organizationId(null)
                .workspaceId(WS_PERSONAL_A)
                .claimedByUserId(USER_A)
                .accountLogin("rajpagare01")
                .accountType("User")
                .status(InstallationStatus.ACTIVE)
                .build());

        Repository repo = repositoryStore.save(Repository.builder()
                .workspaceId(WS_PERSONAL_A)
                .scope("PERSONAL")
                .githubRepoId(992001L)
                .installationId(instId)
                .name("case-branches")
                .fullName("rajpagare01/case-branches")
                .defaultBranch("feature")
                .isPrivate(false)
                .syncStatus(RepositorySyncStatus.PENDING)
                .build());

        String upperSha = "aaaa1111bbbb2222cccc3333dddd4444eeee5555";
        String lowerSha = "1111aaaa2222bbbb3333cccc4444dddd5555eeee";
        GitHubRepositoryMetadata meta = new GitHubRepositoryMetadata(
                992001L, instId, "case-branches", "rajpagare01/case-branches", false, "feature", "rajpagare01");
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/case-branches")).thenReturn(meta);

        // Order 1: 'Feature' appears BEFORE 'feature' — verify BOTH branches resolve their own SHA
        when(gitHubAppClient.listBranches(instId, "rajpagare01/case-branches"))
                .thenReturn(List.of(
                        new GitHubBranchMetadata("Feature", upperSha, false),
                        new GitHubBranchMetadata("feature", lowerSha, false)
                ));

        RepositorySyncStatusDTO lowerOrder1 = service.reconcileRepository(null, WS_PERSONAL_A, repo.getId(), "feature");
        assertThat(lowerOrder1.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(lowerOrder1.getLatestObservedSha()).isEqualTo(lowerSha);

        RepositorySyncStatusDTO upperOrder1 = service.reconcileRepository(null, WS_PERSONAL_A, repo.getId(), "Feature");
        assertThat(upperOrder1.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(upperOrder1.getLatestObservedSha()).isEqualTo(upperSha);

        // Order 2: 'feature' appears BEFORE 'Feature' — verify BOTH branches resolve their own SHA
        when(gitHubAppClient.listBranches(instId, "rajpagare01/case-branches"))
                .thenReturn(List.of(
                        new GitHubBranchMetadata("feature", lowerSha, false),
                        new GitHubBranchMetadata("Feature", upperSha, false)
                ));

        RepositorySyncStatusDTO upperOrder2 = service.reconcileRepository(null, WS_PERSONAL_A, repo.getId(), "Feature");
        assertThat(upperOrder2.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(upperOrder2.getLatestObservedSha()).isEqualTo(upperSha);

        RepositorySyncStatusDTO lowerOrder2 = service.reconcileRepository(null, WS_PERSONAL_A, repo.getId(), "feature");
        assertThat(lowerOrder2.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(lowerOrder2.getLatestObservedSha()).isEqualTo(lowerSha);
    }

    @Test
    @DisplayName("Issue 2: confirmed empty repo (HTTP 409 Git Repository is empty) syncs while commit detail rate limit returns PENDING/RATE_LIMITED")
    void reconcileDistinguishesConfirmedEmptyFromRateLimitedCommitIndexing() {
        long instId = 828282L;
        installationStore.save(GitHubInstallation.builder()
                .installationId(instId)
                .scope("PERSONAL")
                .organizationId(null)
                .workspaceId(WS_PERSONAL_A)
                .claimedByUserId(USER_A)
                .accountLogin("rajpagare01")
                .accountType("User")
                .status(InstallationStatus.ACTIVE)
                .build());

        Repository emptyRepo = repositoryStore.save(Repository.builder()
                .workspaceId(WS_PERSONAL_A)
                .scope("PERSONAL")
                .githubRepoId(993001L)
                .installationId(instId)
                .name("empty-409")
                .fullName("rajpagare01/empty-409")
                .defaultBranch("main")
                .isPrivate(false)
                .syncStatus(RepositorySyncStatus.PENDING)
                .build());

        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/empty-409")).thenReturn(
                new GitHubRepositoryMetadata(993001L, instId, "empty-409", "rajpagare01/empty-409", false, "main", "rajpagare01"));
        when(gitHubAppClient.listBranches(instId, "rajpagare01/empty-409")).thenReturn(List.of());
        when(gitHubAppClient.listCommits(instId, "rajpagare01/empty-409", "main", 1))
                .thenThrow(new GitHubApiException("GitHub API error HTTP 409 for list commits. Body: {\"message\":\"Git Repository is empty.\"}"));

        RepositorySyncStatusDTO emptyRes = service.reconcileRepository(null, WS_PERSONAL_A, emptyRepo.getId(), null);
        assertThat(emptyRes.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(emptyRes.getSyncOutcome()).isEqualTo("COMPLETED");
        assertThat(emptyRes.getLastSyncedAt()).isNotNull();
        assertThat(emptyRes.getLastError()).isNull();

        // Rate limit during commit detail fetch must defer (PENDING / RATE_LIMITED) without marking SYNCED
        AiServiceClient aiClientMock = mock(AiServiceClient.class);
        RepositoryApplicationService aiAwareService = new RepositoryApplicationService(
                repositoryStore,
                installationStore,
                pullRequestRepository,
                commitRepository,
                outboxService,
                gitHubAppClient,
                gitHubAppConfig,
                aiClientMock
        );
        aiAwareService.setWorkspaceRepository(workspaceRepository);

        String priorIndexed = "0000111122223333444455556666777788889999";
        String nextHead = "ffff111122223333444455556666777788889999";
        Instant priorSync = Instant.parse("2026-11-10T10:00:00Z");
        Repository rateLimitedRepo = repositoryStore.save(Repository.builder()
                .workspaceId(WS_PERSONAL_A)
                .scope("PERSONAL")
                .githubRepoId(993002L)
                .installationId(instId)
                .name("rate-limited-commit")
                .fullName("rajpagare01/rate-limited-commit")
                .defaultBranch("main")
                .isPrivate(true)
                .latestObservedSha(priorIndexed)
                .latestIndexedSha(priorIndexed)
                .lastSyncedAt(priorSync)
                .syncStatus(RepositorySyncStatus.SYNCED)
                .build());

        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/rate-limited-commit")).thenReturn(
                new GitHubRepositoryMetadata(993002L, instId, "rate-limited-commit", "rajpagare01/rate-limited-commit", true, "main", "rajpagare01"));
        when(gitHubAppClient.listBranches(instId, "rajpagare01/rate-limited-commit")).thenReturn(
                List.of(new GitHubBranchMetadata("main", nextHead, false)));
        when(gitHubAppClient.getCommitDetail(instId, "rajpagare01/rate-limited-commit", nextHead))
                .thenThrow(new GitHubRateLimitException("GitHub API rate limit exceeded (HTTP 403)", 45L, 0, 1_800_000_000L));

        RepositorySyncStatusDTO rateRes = aiAwareService.reconcileRepository(null, WS_PERSONAL_A, rateLimitedRepo.getId(), null);
        assertThat(rateRes.getSyncStatus()).isEqualTo(RepositorySyncStatus.PENDING);
        assertThat(rateRes.getSyncOutcome()).isEqualTo("RATE_LIMITED");
        assertThat(rateRes.getRetryAfterSeconds()).isEqualTo(45L);
        assertThat(rateRes.getLastSyncedAt()).isEqualTo(priorSync);
        assertThat(rateRes.getLatestIndexedSha()).isEqualTo(priorIndexed);
        verifyNoInteractions(aiClientMock);
    }

    private static String generateRsaKey() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            String base64 = Base64.getEncoder().encodeToString(gen.generateKeyPair().getPrivate().getEncoded());
            return "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----";
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
