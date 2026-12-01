package com.forgeai.sourcecontrol;

import com.forgeai.sourcecontrol.application.service.RepositoryApplicationService;
import com.forgeai.sourcecontrol.domain.exception.DuplicateResourceException;
import com.forgeai.sourcecontrol.domain.model.*;
import com.forgeai.sourcecontrol.domain.repository.*;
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
        ResponseEntity<List<Repository>> batchRes = controller.batchConnectRepositories(
                new RepositoryController.BatchConnectRequest(List.of("rajpagare01/ForgeAI"), WS_PERSONAL_A));
        assertThat(batchRes.getBody()).hasSize(1);
        UUID connectedId = batchRes.getBody().get(0).getId();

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

        // Retry after repo has commits: initial sync now succeeds without duplicating the repo
        reset(gitHubAppClient);
        when(gitHubAppClient.getVerifiedRepository(instId, "rajpagare01/Bank-managment-system")).thenReturn(emptyMeta);
        when(gitHubAppClient.listCommits(instId, "rajpagare01/Bank-managment-system", "main", 30)).thenReturn(List.of());
        when(gitHubAppClient.listPullRequests(instId, "rajpagare01/Bank-managment-system")).thenReturn(List.of());
        when(gitHubAppClient.listBranches(instId, "rajpagare01/Bank-managment-system")).thenReturn(List.of());
        when(gitHubAppClient.listCommits(instId, "rajpagare01/Bank-managment-system", "main", 1)).thenReturn(List.of());

        Repository retriedConnect = service.connectRepository(null, WS_PERSONAL_A, "rajpagare01/Bank-managment-system", USER_A);
        assertThat(retriedConnect.getId()).isEqualTo(failedConnect.getId());
        assertThat(retriedConnect.getSyncStatus()).isEqualTo(RepositorySyncStatus.SYNCED);
        assertThat(retriedConnect.getSyncOutcome()).isEqualTo("COMPLETED");
        assertThat(retriedConnect.getLastError()).isNull();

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
