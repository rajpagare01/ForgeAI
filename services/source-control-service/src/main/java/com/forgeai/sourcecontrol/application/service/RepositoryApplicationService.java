package com.forgeai.sourcecontrol.application.service;

import com.forgeai.sourcecontrol.domain.event.RepositoryConnectedEvent;
import com.forgeai.sourcecontrol.domain.exception.DuplicateResourceException;
import com.forgeai.sourcecontrol.domain.exception.ResourceNotFoundException;
import com.forgeai.sourcecontrol.domain.model.GitHubInstallation;
import com.forgeai.sourcecontrol.domain.model.InstallationStatus;
import com.forgeai.sourcecontrol.domain.model.PullRequest;
import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.repository.GitHubInstallationRepository;
import com.forgeai.sourcecontrol.domain.repository.RepositoryRepository;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAccessDeniedException;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppClient;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppConfig;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubInstallationDetails;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubRepositoryMetadata;
import com.forgeai.sourcecontrol.infrastructure.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import com.forgeai.sourcecontrol.domain.model.Commit;
import com.forgeai.sourcecontrol.infrastructure.ai.AiServiceClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Application service for repository management.
 *
 * <p>
 * All repository connection operations require a real GitHub App installation.
 * No fake installation IDs, no random repository IDs, and no caller-supplied
 * repository metadata are accepted. All authoritative data comes from GitHub.
 */
@Slf4j
@Service
public class RepositoryApplicationService {

    /**
     * Quarantine sentinel — installations without a claimed organization are held
     * here.
     */
    private static final UUID QUARANTINE_ORG_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");

    private final RepositoryRepository repositoryRepository;
    private final GitHubInstallationRepository installationRepository;
    private final com.forgeai.sourcecontrol.domain.repository.PullRequestRepository pullRequestRepository;
    private final com.forgeai.sourcecontrol.domain.repository.CommitRepository commitRepository;
    private final OutboxService outboxService;
    private final GitHubAppClient gitHubAppClient;
    private final GitHubAppConfig gitHubAppConfig;
    private final com.forgeai.sourcecontrol.infrastructure.ai.AiServiceClient aiServiceClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.forgeai.sourcecontrol.infrastructure.metrics.InstallationTelemetryReconciler telemetryReconciler;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.forgeai.sourcecontrol.infrastructure.persistence.repository.SpringDataWorkspaceRepository workspaceRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.forgeai.sourcecontrol.infrastructure.identity.IdentityServiceClient identityServiceClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.forgeai.sourcecontrol.infrastructure.messaging.WorkflowRunTestingServiceForwarder workflowRunTestingServiceForwarder;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GitHubInstallationDiscoveryService discoveryService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private RepositoryGovernanceService governanceService;

    public void setGovernanceService(RepositoryGovernanceService governanceService) {
        this.governanceService = governanceService;
    }

    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    public void setDiscoveryService(GitHubInstallationDiscoveryService discoveryService) {
        this.discoveryService = discoveryService;
    }

    public void setWorkspaceRepository(
            com.forgeai.sourcecontrol.infrastructure.persistence.repository.SpringDataWorkspaceRepository workspaceRepository) {
        this.workspaceRepository = workspaceRepository;
    }

    public void setIdentityServiceClient(
            com.forgeai.sourcecontrol.infrastructure.identity.IdentityServiceClient identityServiceClient) {
        this.identityServiceClient = identityServiceClient;
    }

    public RepositoryApplicationService(
            RepositoryRepository repositoryRepository,
            GitHubInstallationRepository installationRepository,
            com.forgeai.sourcecontrol.domain.repository.PullRequestRepository pullRequestRepository,
            OutboxService outboxService,
            GitHubAppClient gitHubAppClient,
            GitHubAppConfig gitHubAppConfig) {
        this(repositoryRepository, installationRepository, pullRequestRepository, null, outboxService, gitHubAppClient,
                gitHubAppConfig, null);
    }

    public RepositoryApplicationService(
            RepositoryRepository repositoryRepository,
            GitHubInstallationRepository installationRepository,
            com.forgeai.sourcecontrol.domain.repository.PullRequestRepository pullRequestRepository,
            com.forgeai.sourcecontrol.domain.repository.CommitRepository commitRepository,
            OutboxService outboxService,
            GitHubAppClient gitHubAppClient,
            GitHubAppConfig gitHubAppConfig) {
        this(repositoryRepository, installationRepository, pullRequestRepository, commitRepository, outboxService,
                gitHubAppClient, gitHubAppConfig, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public RepositoryApplicationService(
            RepositoryRepository repositoryRepository,
            GitHubInstallationRepository installationRepository,
            com.forgeai.sourcecontrol.domain.repository.PullRequestRepository pullRequestRepository,
            com.forgeai.sourcecontrol.domain.repository.CommitRepository commitRepository,
            OutboxService outboxService,
            GitHubAppClient gitHubAppClient,
            GitHubAppConfig gitHubAppConfig,
            com.forgeai.sourcecontrol.infrastructure.ai.AiServiceClient aiServiceClient) {
        this.repositoryRepository = repositoryRepository;
        this.installationRepository = installationRepository;
        this.pullRequestRepository = pullRequestRepository;
        this.commitRepository = commitRepository;
        this.outboxService = outboxService;
        this.gitHubAppClient = gitHubAppClient;
        this.gitHubAppConfig = gitHubAppConfig;
        this.aiServiceClient = aiServiceClient;
    }

    // -------------------------------------------------------------------------
    // Reads
    // -------------------------------------------------------------------------

    @Transactional
    public List<com.forgeai.sourcecontrol.domain.model.PullRequest> listPullRequests(
            UUID organizationId, UUID repositoryId) {
        return listPullRequests(organizationId, null, repositoryId);
    }

    @Transactional
    public List<com.forgeai.sourcecontrol.domain.model.PullRequest> listPullRequests(
            UUID organizationId, UUID workspaceId, UUID repositoryId) {
        return listPullRequests(organizationId, workspaceId, repositoryId,
                com.forgeai.sourcecontrol.infrastructure.security.TenantContext.getUserId());
    }

    @Transactional(readOnly = true)
    public List<com.forgeai.sourcecontrol.domain.model.PullRequest> listPullRequests(
            UUID organizationId, UUID workspaceId, UUID repositoryId, UUID callerUserId) {
        UUID effectiveWsId = resolveEffectiveWorkspaceId(organizationId, workspaceId, callerUserId);
        validateWorkspaceAccess(effectiveWsId, organizationId, callerUserId);
        if (repositoryId != null) {
            getRepository(organizationId, effectiveWsId, repositoryId, callerUserId);
            List<com.forgeai.sourcecontrol.domain.model.PullRequest> prs = pullRequestRepository
                    .findAllByRepositoryId(repositoryId);
            return prs != null ? prs : java.util.Collections.emptyList();
        }
        if (organizationId != null && !isPersonalWorkspace(effectiveWsId)) {
            List<com.forgeai.sourcecontrol.domain.model.PullRequest> orgPrs = pullRequestRepository
                    .findAllByOrganizationId(organizationId);
            if (!orgPrs.isEmpty()) {
                return orgPrs;
            }
        }
        List<UUID> personalRepoIds = repositoryRepository.findAllByWorkspaceId(effectiveWsId).stream()
                .filter(r -> r.getOrganizationId() == null && "PERSONAL".equalsIgnoreCase(r.getScope()))
                .map(Repository::getId)
                .filter(java.util.Objects::nonNull)
                .toList();
        if (personalRepoIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        return pullRequestRepository.findAllByRepositoryIdIn(personalRepoIds);
    }

    @Transactional(readOnly = true)
    public List<Repository> listRepositories(UUID organizationId) {
        return listRepositories(organizationId, null);
    }

    @Transactional(readOnly = true)
    public List<Repository> listRepositories(UUID organizationId, UUID workspaceId) {
        return listRepositories(organizationId, workspaceId,
                com.forgeai.sourcecontrol.infrastructure.security.TenantContext.getUserId());
    }

    @Transactional(readOnly = true)
    public List<Repository> listRepositories(UUID organizationId, UUID workspaceId, UUID callerUserId) {
        ResolvedRepositoryScope resolved = resolveRepositoryScope(organizationId, workspaceId, callerUserId);
        List<Repository> result;
        if (resolved.organizationScoped()) {
            List<Repository> orgRepos = repositoryRepository.findAllByOrganizationId(resolved.organizationId());
            if (!orgRepos.isEmpty()) {
                result = orgRepos;
            } else {
                result = java.util.Collections.emptyList();
            }
        } else {
            List<Repository> wsRepos = repositoryRepository.findAllByWorkspaceId(resolved.workspaceId());
            if (!wsRepos.isEmpty()) {
                result = wsRepos.stream()
                        .filter(r -> r.getOrganizationId() == null && "PERSONAL".equalsIgnoreCase(r.getScope()))
                        .toList();
            } else {
                result = java.util.Collections.emptyList();
            }
        }
        return result.stream()
                .sorted(java.util.Comparator
                        .comparing((Repository r) -> r.getFullName() != null ? r.getFullName().toLowerCase() : "")
                        .thenComparing(r -> r.getId() != null ? r.getId() : UUID.randomUUID()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Repository getRepository(UUID organizationId, UUID repositoryId) {
        return getRepository(organizationId, null, repositoryId);
    }

    @Transactional(readOnly = true)
    public Repository getRepository(UUID organizationId, UUID workspaceId, UUID repositoryId) {
        return getRepository(organizationId, workspaceId, repositoryId,
                com.forgeai.sourcecontrol.infrastructure.security.TenantContext.getUserId());
    }

    @Transactional(readOnly = true)
    public Repository getRepository(UUID organizationId, UUID workspaceId, UUID repositoryId, UUID callerUserId) {
        ResolvedRepositoryScope resolved = resolveRepositoryScope(organizationId, workspaceId, callerUserId);
        if (resolved.organizationScoped()) {
            var repoOpt = repositoryRepository.findByIdAndOrganizationId(repositoryId, resolved.organizationId());
            if (repoOpt.isPresent()) {
                return repoOpt.get();
            }
        }
        Repository repo = repositoryRepository.findByIdAndWorkspaceId(repositoryId, resolved.workspaceId())
                .or(() -> resolved.organizationScoped()
                        ? repositoryRepository.findByIdAndOrganizationId(repositoryId, resolved.organizationId())
                        : java.util.Optional.empty())
                .orElseThrow(() -> new ResourceNotFoundException("Repository not found: " + repositoryId));
        if (!resolved.organizationScoped()
                && (repo.getOrganizationId() != null || !"PERSONAL".equalsIgnoreCase(repo.getScope()))) {
            throw new ResourceNotFoundException("Repository not found: " + repositoryId);
        }
        if (repo.getOrganizationId() == null && !"PERSONAL".equalsIgnoreCase(repo.getScope())) {
            throw new ResourceNotFoundException("Repository not found: " + repositoryId);
        }
        validateWorkspaceAccess(repo.getWorkspaceId(), resolved.organizationId(), callerUserId);
        return repo;
    }

    @Transactional
    public List<com.forgeai.sourcecontrol.domain.model.Commit> listCommits(UUID organizationId, UUID repositoryId) {
        return listCommits(organizationId, null, repositoryId);
    }

    @Transactional
    public List<com.forgeai.sourcecontrol.domain.model.Commit> listCommits(
            UUID organizationId, UUID workspaceId, UUID repositoryId) {
        return listCommits(organizationId, workspaceId, repositoryId, null);
    }

    @Transactional
    public List<com.forgeai.sourcecontrol.domain.model.Commit> listCommits(
            UUID organizationId, UUID workspaceId, UUID repositoryId, String branch) {
        requireTenantOrWorkspace(organizationId, workspaceId);
        getRepository(organizationId, workspaceId, repositoryId);
        if (branch != null && !branch.isBlank()) {
            return syncCommits(organizationId, workspaceId, repositoryId, branch);
        }
        return commitRepository.findAllByRepositoryId(repositoryId);
    }

    @Transactional(readOnly = true)
    public List<com.forgeai.sourcecontrol.infrastructure.github.GitHubBranchMetadata> listBranches(
            UUID organizationId, UUID repositoryId) {
        return listBranches(organizationId, null, repositoryId);
    }

    @Transactional(readOnly = true)
    public List<com.forgeai.sourcecontrol.infrastructure.github.GitHubBranchMetadata> listBranches(
            UUID organizationId, UUID workspaceId, UUID repositoryId) {
        requireTenantOrWorkspace(organizationId, workspaceId);
        Repository repo = getRepository(organizationId, workspaceId, repositoryId);
        if (gitHubAppConfig.isConfigured() && repo.getInstallationId() != null && repo.getInstallationId() > 0) {
            try {
                var branches = gitHubAppClient.listBranches(repo.getInstallationId(), repo.getFullName());
                if (branches != null && !branches.isEmpty()) {
                    return branches;
                }
            } catch (Exception e) {
                log.warn("[GitHub] Could not fetch branches for {}: {}", repo.getFullName(), e.getMessage());
            }
        }
        String defaultBranch = repo.getDefaultBranch() != null ? repo.getDefaultBranch() : "main";
        String sha = repo.getLatestObservedSha() != null ? repo.getLatestObservedSha() : "HEAD";
        return List
                .of(new com.forgeai.sourcecontrol.infrastructure.github.GitHubBranchMetadata(defaultBranch, sha, true));
    }

    @Transactional
    public List<com.forgeai.sourcecontrol.domain.model.Commit> syncCommits(UUID organizationId, UUID repositoryId) {
        return syncCommits(organizationId, null, repositoryId, null);
    }

    @Transactional
    public List<com.forgeai.sourcecontrol.domain.model.Commit> syncCommits(
            UUID organizationId, UUID workspaceId, UUID repositoryId) {
        return syncCommits(organizationId, workspaceId, repositoryId, null);
    }

    @Transactional
    public List<com.forgeai.sourcecontrol.domain.model.Commit> syncCommits(
            UUID organizationId, UUID workspaceId, UUID repositoryId, String branch) {
        requireTenantOrWorkspace(organizationId, workspaceId);
        Repository repo = getRepository(organizationId, workspaceId, repositoryId);
        List<com.forgeai.sourcecontrol.infrastructure.github.GitHubCommitMetadata> ghCommits = gitHubAppClient
                .listCommits(repo.getInstallationId(), repo.getFullName(), branch, 30);

        List<com.forgeai.sourcecontrol.domain.model.Commit> savedList = new java.util.ArrayList<>();
        if (commitRepository == null) {
            return savedList;
        }
        for (var ghCommit : ghCommits) {
            Optional<com.forgeai.sourcecontrol.domain.model.Commit> existing = commitRepository
                    .findByRepositoryIdAndSha(repo.getId(), ghCommit.sha());
            if (existing.isPresent()) {
                com.forgeai.sourcecontrol.domain.model.Commit c = existing.get();
                c.setMessage(ghCommit.message());
                c.setAuthorName(ghCommit.authorName());
                c.setAuthorEmail(ghCommit.authorEmail());
                c.setCommittedAt(ghCommit.committedAt());
                savedList.add(commitRepository.save(c));
            } else {
                com.forgeai.sourcecontrol.domain.model.Commit c = com.forgeai.sourcecontrol.domain.model.Commit
                        .builder()
                        .organizationId(repo.getOrganizationId())
                        .workspaceId(repo.getWorkspaceId())
                        .repositoryId(repo.getId())
                        .sha(ghCommit.sha())
                        .message(ghCommit.message())
                        .authorName(ghCommit.authorName())
                        .authorEmail(ghCommit.authorEmail())
                        .committedAt(ghCommit.committedAt())
                        .createdAt(Instant.now())
                        .build();
                com.forgeai.sourcecontrol.domain.model.Commit savedCommit = commitRepository.save(c);
                savedList.add(savedCommit);
                if (outboxService != null) {
                    com.forgeai.sourcecontrol.domain.event.CommitCreatedEvent commitEvent = com.forgeai.sourcecontrol.domain.event.CommitCreatedEvent
                            .builder()
                            .commitId(savedCommit.getId())
                            .organizationId(repo.getOrganizationId())
                            .workspaceId(repo.getWorkspaceId())
                            .repositoryId(repo.getId())
                            .sha(savedCommit.getSha())
                            .message(savedCommit.getMessage())
                            .authorName(savedCommit.getAuthorName())
                            .authorEmail(savedCommit.getAuthorEmail())
                            .committedAt(savedCommit.getCommittedAt())
                            .timestamp(Instant.now())
                            .build();
                    outboxService.publish(commitEvent, "sync-commit-" + savedCommit.getSha(), "Commit",
                            savedCommit.getId() != null ? savedCommit.getId().toString() : savedCommit.getSha());
                }
            }
        }
        log.info("[GitHub] Synchronized {} commits for repo: {} (branch: {})", savedList.size(), repo.getFullName(),
                branch);
        return savedList;
    }

    @Transactional
    public List<com.forgeai.sourcecontrol.domain.model.PullRequest> syncPullRequests(UUID organizationId,
            UUID repositoryId) {
        return syncPullRequests(organizationId, null, repositoryId);
    }

    @Transactional
    public List<com.forgeai.sourcecontrol.domain.model.PullRequest> syncPullRequests(
            UUID organizationId, UUID workspaceId, UUID repositoryId) {
        requireTenantOrWorkspace(organizationId, workspaceId);
        Repository repo = getRepository(organizationId, workspaceId, repositoryId);
        List<com.forgeai.sourcecontrol.infrastructure.github.GitHubPullRequestMetadata> ghPrs = gitHubAppClient
                .listPullRequests(repo.getInstallationId(), repo.getFullName());

        if (ghPrs == null || ghPrs.isEmpty()) {
            return java.util.Collections.emptyList();
        }

        List<com.forgeai.sourcecontrol.domain.model.PullRequest> savedList = new java.util.ArrayList<>();
        for (var ghPr : ghPrs) {
            Optional<com.forgeai.sourcecontrol.domain.model.PullRequest> existing = pullRequestRepository
                    .findByRepositoryIdAndNumber(repo.getId(), ghPr.number());
            com.forgeai.sourcecontrol.domain.model.PullRequestStatus status = "closed".equalsIgnoreCase(ghPr.state())
                    ? (ghPr.mergedAt() != null ? com.forgeai.sourcecontrol.domain.model.PullRequestStatus.MERGED
                            : com.forgeai.sourcecontrol.domain.model.PullRequestStatus.CLOSED)
                    : com.forgeai.sourcecontrol.domain.model.PullRequestStatus.OPEN;

            if (existing.isPresent()) {
                var pr = existing.get();
                var oldStatus = pr.getStatus();
                pr.setTitle(ghPr.title());
                pr.setBody(ghPr.body());
                pr.setSourceBranch(ghPr.sourceBranch());
                pr.setTargetBranch(ghPr.targetBranch());
                if (ghPr.headSha() != null && !ghPr.headSha().isBlank()) {
                    pr.setHeadSha(ghPr.headSha());
                }
                pr.setStatus(status);
                pr.setUpdatedAt(Instant.now());
                var savedPr = pullRequestRepository.save(pr);
                savedList.add(savedPr);
                if (outboxService != null && status == com.forgeai.sourcecontrol.domain.model.PullRequestStatus.MERGED
                        && oldStatus != com.forgeai.sourcecontrol.domain.model.PullRequestStatus.MERGED) {
                    com.forgeai.sourcecontrol.domain.event.PullRequestMergedEvent mergedEvent = com.forgeai.sourcecontrol.domain.event.PullRequestMergedEvent
                            .builder()
                            .pullRequestId(savedPr.getId())
                            .organizationId(repo.getOrganizationId())
                            .workspaceId(repo.getWorkspaceId())
                            .repositoryId(repo.getId())
                            .githubPrId(savedPr.getGithubPrId())
                            .number(savedPr.getNumber())
                            .title(savedPr.getTitle())
                            .mergedBy(ghPr.authorLogin())
                            .mergedAt(ghPr.mergedAt() != null ? ghPr.mergedAt() : Instant.now())
                            .timestamp(Instant.now())
                            .build();
                    outboxService.publish(mergedEvent, "sync-pr-merged-" + savedPr.getId(), "PullRequest",
                            savedPr.getId() != null ? savedPr.getId().toString() : String.valueOf(savedPr.getNumber()));
                }
            } else {
                var pr = com.forgeai.sourcecontrol.domain.model.PullRequest.builder()
                        .organizationId(repo.getOrganizationId())
                        .workspaceId(repo.getWorkspaceId())
                        .repositoryId(repo.getId())
                        .githubPrId(ghPr.githubPrId())
                        .number(ghPr.number())
                        .title(ghPr.title())
                        .body(ghPr.body())
                        .sourceBranch(ghPr.sourceBranch())
                        .targetBranch(ghPr.targetBranch())
                        .headSha(ghPr.headSha())
                        .status(status)
                        .authorGithubId(ghPr.authorLogin())
                        .createdAt(ghPr.createdAt() != null ? ghPr.createdAt() : Instant.now())
                        .updatedAt(ghPr.updatedAt() != null ? ghPr.updatedAt() : Instant.now())
                        .build();
                com.forgeai.sourcecontrol.domain.model.PullRequest savedPr = pullRequestRepository.save(pr);
                savedList.add(savedPr);
                if (outboxService != null) {
                    if (status == com.forgeai.sourcecontrol.domain.model.PullRequestStatus.OPEN) {
                        com.forgeai.sourcecontrol.domain.event.PullRequestOpenedEvent prEvent = com.forgeai.sourcecontrol.domain.event.PullRequestOpenedEvent
                                .builder()
                                .pullRequestId(savedPr.getId())
                                .organizationId(repo.getOrganizationId())
                                .workspaceId(repo.getWorkspaceId())
                                .repositoryId(repo.getId())
                                .githubPrId(savedPr.getGithubPrId())
                                .number(savedPr.getNumber())
                                .title(savedPr.getTitle())
                                .body(savedPr.getBody())
                                .sourceBranch(savedPr.getSourceBranch())
                                .targetBranch(savedPr.getTargetBranch())
                                .authorGithubId(savedPr.getAuthorGithubId())
                                .timestamp(Instant.now())
                                .build();
                        outboxService.publish(prEvent, "sync-pr-" + savedPr.getId(), "PullRequest",
                                savedPr.getId() != null ? savedPr.getId().toString()
                                        : String.valueOf(savedPr.getNumber()));
                    } else if (status == com.forgeai.sourcecontrol.domain.model.PullRequestStatus.MERGED) {
                        com.forgeai.sourcecontrol.domain.event.PullRequestMergedEvent mergedEvent = com.forgeai.sourcecontrol.domain.event.PullRequestMergedEvent
                                .builder()
                                .pullRequestId(savedPr.getId())
                                .organizationId(repo.getOrganizationId())
                                .workspaceId(repo.getWorkspaceId())
                                .repositoryId(repo.getId())
                                .githubPrId(savedPr.getGithubPrId())
                                .number(savedPr.getNumber())
                                .title(savedPr.getTitle())
                                .mergedBy(ghPr.authorLogin())
                                .mergedAt(ghPr.mergedAt() != null ? ghPr.mergedAt() : Instant.now())
                                .timestamp(Instant.now())
                                .build();
                        outboxService.publish(mergedEvent, "sync-pr-merged-" + savedPr.getId(), "PullRequest",
                                savedPr.getId() != null ? savedPr.getId().toString()
                                        : String.valueOf(savedPr.getNumber()));
                    }
                }
            }
        }
        log.info("[GitHub] Synchronized {} pull requests for repo: {}", savedList.size(), repo.getFullName());
        return savedList;
    }

    @Transactional
    public com.forgeai.sourcecontrol.domain.model.PullRequestChangeSet getPullRequestChanges(
            UUID organizationId, UUID repositoryId, int prNumber) {
        return getPullRequestChanges(organizationId, null, repositoryId, prNumber);
    }

    @Transactional
    public com.forgeai.sourcecontrol.domain.model.PullRequestChangeSet getPullRequestChanges(
            UUID organizationId, UUID workspaceId, UUID repositoryId, int prNumber) {
        requireTenantOrWorkspace(organizationId, workspaceId);
        Repository repo = getRepository(organizationId, workspaceId, repositoryId);

        if (gitHubAppConfig.isConfigured()) {
            try {
                var detail = gitHubAppClient.getPullRequestDetail(repo.getInstallationId(), repo.getFullName(),
                        prNumber);
                List<com.forgeai.sourcecontrol.infrastructure.github.GitHubPullRequestFile> enrichedFiles = new java.util.ArrayList<>();
                if (detail.files() != null) {
                    int syncFileFetches = 0;
                    final int MAX_SYNC_FILE_FETCH = 15;
                    for (var f : detail.files()) {
                        String content = null;
                        if (!"removed".equalsIgnoreCase(f.status())) {
                            if (syncFileFetches < MAX_SYNC_FILE_FETCH) {
                                content = gitHubAppClient
                                        .getFileContent(repo.getInstallationId(), repo.getFullName(), f.filename(),
                                                detail.headSha())
                                        .orElse(null);
                                syncFileFetches++;
                            }
                        }
                        enrichedFiles.add(new com.forgeai.sourcecontrol.infrastructure.github.GitHubPullRequestFile(
                                f.filename(), f.status(), f.additions(), f.deletions(), f.changes(),
                                f.patch(), f.rawUrl(), f.contentsUrl(), content));
                    }
                }

                // Update or save local pull request record
                Optional<com.forgeai.sourcecontrol.domain.model.PullRequest> existing = pullRequestRepository
                        .findByRepositoryIdAndNumber(repo.getId(), prNumber);
                com.forgeai.sourcecontrol.domain.model.PullRequestStatus status;
                if (existing.isPresent() && existing.get()
                        .getStatus() == com.forgeai.sourcecontrol.domain.model.PullRequestStatus.MERGED) {
                    status = com.forgeai.sourcecontrol.domain.model.PullRequestStatus.MERGED;
                } else {
                    status = "closed".equalsIgnoreCase(detail.state())
                            ? com.forgeai.sourcecontrol.domain.model.PullRequestStatus.CLOSED
                            : com.forgeai.sourcecontrol.domain.model.PullRequestStatus.OPEN;
                }

                if (existing.isPresent()) {
                    var pr = existing.get();
                    pr.setTitle(detail.title());
                    pr.setBody(detail.body());
                    pr.setSourceBranch(detail.sourceBranch());
                    pr.setTargetBranch(detail.targetBranch());
                    if (detail.headSha() != null && !detail.headSha().isBlank()) {
                        pr.setHeadSha(detail.headSha());
                    }
                    pr.setStatus(status);
                    pr.setUpdatedAt(Instant.now());
                    pullRequestRepository.save(pr);
                } else {
                    var pr = com.forgeai.sourcecontrol.domain.model.PullRequest.builder()
                            .organizationId(repo.getOrganizationId())
                            .workspaceId(repo.getWorkspaceId())
                            .repositoryId(repo.getId())
                            .githubPrId(detail.githubPrId())
                            .number(detail.number())
                            .title(detail.title())
                            .body(detail.body())
                            .sourceBranch(detail.sourceBranch())
                            .targetBranch(detail.targetBranch())
                            .headSha(detail.headSha())
                            .status(status)
                            .authorGithubId(detail.authorLogin())
                            .createdAt(detail.createdAt() != null ? detail.createdAt() : Instant.now())
                            .updatedAt(detail.updatedAt() != null ? detail.updatedAt() : Instant.now())
                            .build();
                    pullRequestRepository.save(pr);
                }

                return com.forgeai.sourcecontrol.domain.model.PullRequestChangeSet.builder()
                        .repositoryId(repo.getId())
                        .repositoryFullName(repo.getFullName())
                        .number(detail.number())
                        .title(detail.title())
                        .body(detail.body())
                        .state(detail.state())
                        .sourceBranch(detail.sourceBranch())
                        .targetBranch(detail.targetBranch())
                        .baseSha(detail.baseSha())
                        .headSha(detail.headSha())
                        .author(detail.authorLogin())
                        .additions(detail.additions())
                        .deletions(detail.deletions())
                        .changedFilesCount(detail.changedFilesCount())
                        .files(enrichedFiles)
                        .createdAt(detail.createdAt())
                        .updatedAt(detail.updatedAt())
                        .build();

            } catch (Exception e) {
                log.warn(
                        "[GitHub] Could not fetch real-time PR changeset from GitHub API ({}); falling back to persisted PR record",
                        e.getMessage());
            }
        }

        // Fallback to persisted pull request record
        var pr = pullRequestRepository.findByRepositoryIdAndNumber(repo.getId(), prNumber)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Pull request #" + prNumber + " not found for repository " + repositoryId));

        return com.forgeai.sourcecontrol.domain.model.PullRequestChangeSet.builder()
                .repositoryId(repo.getId())
                .repositoryFullName(repo.getFullName())
                .number(pr.getNumber())
                .title(pr.getTitle())
                .body(pr.getBody())
                .state(pr.getStatus() != null ? pr.getStatus().name() : "OPEN")
                .sourceBranch(pr.getSourceBranch())
                .targetBranch(pr.getTargetBranch())
                .baseSha("")
                .headSha(pr.getHeadSha() != null ? pr.getHeadSha() : "")
                .author(pr.getAuthorGithubId())
                .additions(0)
                .deletions(0)
                .changedFilesCount(0)
                .files(List.of())
                .createdAt(pr.getCreatedAt())
                .updatedAt(pr.getUpdatedAt())
                .build();
    }

    @Transactional(readOnly = true)
    public PullRequest getPullRequest(UUID organizationId, UUID repositoryId, int prNumber) {
        return getPullRequest(organizationId, null, repositoryId, prNumber);
    }

    @Transactional(readOnly = true)
    public PullRequest getPullRequest(UUID organizationId, UUID workspaceId, UUID repositoryId, int prNumber) {
        requireTenantOrWorkspace(organizationId, workspaceId);
        Repository repo = getRepository(organizationId, workspaceId, repositoryId);
        return pullRequestRepository.findByRepositoryIdAndNumber(repo.getId(), prNumber)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Pull request #" + prNumber + " not found for repository " + repositoryId));
    }

    // -------------------------------------------------------------------------
    // Installation claim
    // -------------------------------------------------------------------------

    /**
     * Claims a quarantined GitHub installation for an authenticated ForgeAI
     * organization.
     *
     * <p>
     * Security contract:
     * <ul>
     * <li>Installation must exist in the local DB with status
     * {@link InstallationStatus#SUSPENDED}
     * and organization ID {@link #QUARANTINE_ORG_ID}.</li>
     * <li>The GitHub App must be configured — we call GitHub to confirm the
     * installation exists.</li>
     * <li>Only the authenticated caller's organization is assigned — never
     * guessed.</li>
     * <li>An organization may claim at most one installation (one-to-one
     * mapping).</li>
     * </ul>
     *
     * @param organizationId authenticated organization (from JWT/gateway)
     * @param installationId GitHub installation_id to claim
     * @return the updated {@link GitHubInstallation}
     */
    @Transactional
    public GitHubInstallation claimInstallation(UUID organizationId, Long installationId) {
        return claimInstallation(organizationId, null, installationId);
    }

    @Transactional
    public GitHubInstallation claimInstallation(UUID organizationId, UUID workspaceId, Long installationId) {
        return claimInstallation(organizationId, workspaceId, installationId,
                com.forgeai.sourcecontrol.infrastructure.security.TenantContext.getUserId());
    }

    @Transactional
    public GitHubInstallation claimInstallation(UUID organizationId, UUID workspaceId, Long installationId,
            UUID callerUserId) {
        requireTenantOrWorkspace(organizationId, workspaceId);
        UUID targetWorkspaceId = workspaceId != null ? workspaceId : organizationId;
        validateWorkspaceAccess(targetWorkspaceId, organizationId, callerUserId);
        gitHubAppConfig.requireConfigured();

        UUID targetOrg = organizationId;
        UUID targetWs = targetWorkspaceId;
        String scope = (targetOrg != null) ? "ORGANIZATION" : "PERSONAL";
        if ("ORGANIZATION".equals(scope)) {
            targetWs = targetOrg;
        } else {
            targetOrg = null;
        }

        // Must not be already claimed by this or another real org / workspace
        Optional<GitHubInstallation> alreadyClaimed = installationRepository.findByInstallationId(installationId);
        if (alreadyClaimed.isPresent()) {
            GitHubInstallation existing = alreadyClaimed.get();
            if (!QUARANTINE_ORG_ID.equals(existing.getOrganizationId())) {
                if (organizationId != null && organizationId.equals(existing.getOrganizationId())) {
                    return existing;
                }
                if (targetWorkspaceId != null && targetWorkspaceId.equals(existing.getWorkspaceId())) {
                    return existing;
                }
                throw new GitHubAccessDeniedException(
                        "Installation " + installationId + " is already claimed by another organization or workspace.");
            }
        }

        // Verify the installation actually exists on GitHub
        String accountLogin = gitHubAppClient.getInstallationAccountLogin(installationId);
        log.info("[GitHub] Verified installation {} belongs to GitHub account '{}'", installationId, accountLogin);

        // Strict Ownership Validation (Anti-Spoofing / Anti-Hijacking)
        if ("PERSONAL".equals(scope) && callerUserId != null && identityServiceClient != null) {
            var profileOpt = identityServiceClient.getUserGitHubProfile(callerUserId);
            if (profileOpt.isEmpty() || !profileOpt.get().connected()) {
                throw new GitHubAccessDeniedException(
                        "User must connect GitHub account before claiming a GitHub App installation.");
            }
            var profile = profileOpt.get();
            boolean loginMatches = profile.githubLogin() != null
                    && profile.githubLogin().equalsIgnoreCase(accountLogin);
            if (!loginMatches) {
                log.warn(
                        "[Security] Installation claim ownership mismatch! Caller login '{}' != Installation account '{}'",
                        profile.githubLogin(), accountLogin);
                throw new GitHubAccessDeniedException(
                        "Installation " + installationId + " belongs to GitHub account '" + accountLogin +
                                "', which does not match your authenticated GitHub account.");
            }
        }

        // Check if tenant already owns a different installation
        Optional<GitHubInstallation> existingInstall = organizationId != null
                ? installationRepository.findByOrganizationId(organizationId)
                : installationRepository.findByWorkspaceId(targetWorkspaceId);

        if (existingInstall.isPresent() && !QUARANTINE_ORG_ID.equals(existingInstall.get().getOrganizationId())) {
            if (!installationId.equals(existingInstall.get().getInstallationId())) {
                throw new GitHubAccessDeniedException(
                        "Tenant already has a claimed GitHub installation (" + existingInstall.get().getInstallationId()
                                + "). " +
                                "Remove it before claiming a different installation.");
            }
        }

        if (alreadyClaimed.isPresent()) {
            // Promote quarantined record
            GitHubInstallation inst = alreadyClaimed.get();
            inst.setOrganizationId(targetOrg);
            inst.setWorkspaceId(targetWs);
            inst.setScope(scope);
            inst.setClaimedByUserId(callerUserId);
            inst.setStatus(InstallationStatus.ACTIVE);
            inst.setUpdatedAt(Instant.now());
            GitHubInstallation saved = installationRepository.save(inst);
            if (telemetryReconciler != null)
                telemetryReconciler.reconcile();
            log.info("[GitHub] Installation {} claimed by orgId={}, wsId={}", installationId, targetOrg, targetWs);
            return saved;
        } else {
            // Installation exists on GitHub but not yet in our DB (e.g. webhook not yet
            // received)
            GitHubInstallation inst = GitHubInstallation.builder()
                    .organizationId(targetOrg)
                    .workspaceId(targetWs)
                    .scope(scope)
                    .installationId(installationId)
                    .accountLogin(accountLogin)
                    .accountType("PERSONAL".equals(scope) ? "User" : "Organization")
                    .claimedByUserId(callerUserId)
                    .status(InstallationStatus.ACTIVE)
                    .createdAt(Instant.now())
                    .updatedAt(Instant.now())
                    .build();
            GitHubInstallation saved = installationRepository.save(inst);
            if (telemetryReconciler != null)
                telemetryReconciler.reconcile();
            log.info("[GitHub] New installation {} registered and claimed by orgId={}, wsId={}", installationId,
                    targetOrg, targetWs);
            return saved;
        }
    }

    /**
     * Lists all GitHub repositories accessible to the installation claimed by this
     * organization or workspace.
     * All data comes from GitHub — no local cache.
     */
    @Transactional
    public List<GitHubRepositoryMetadata> listAvailableRepositories(UUID organizationId) {
        return listAvailableRepositories(organizationId, null);
    }

    @Transactional
    public List<GitHubRepositoryMetadata> listAvailableRepositories(UUID organizationId, UUID workspaceId) {
        return listAvailableRepositories(organizationId, workspaceId,
                com.forgeai.sourcecontrol.infrastructure.security.TenantContext.getUserId());
    }

    @Transactional
    public List<GitHubRepositoryMetadata> listAvailableRepositories(UUID organizationId, UUID workspaceId,
            UUID callerUserId) {
        requireTenantOrWorkspace(organizationId, workspaceId);
        UUID effectiveWsId = resolveEffectiveWorkspaceId(organizationId, workspaceId, callerUserId);
        validateWorkspaceAccess(effectiveWsId, organizationId, callerUserId);
        gitHubAppConfig.requireConfigured();

        GitHubInstallation installation = getClaimedInstallation(organizationId, workspaceId, callerUserId);
        return gitHubAppClient.listInstallationRepositories(installation.getInstallationId());
    }

    // -------------------------------------------------------------------------
    // Repository connection (production-only, no fake data)
    // -------------------------------------------------------------------------

    /**
     * Connects a repository to this ForgeAI organization or workspace.
     */
    public Repository connectRepository(UUID organizationId, String fullName) {
        return connectRepository(organizationId, null, fullName);
    }

    public Repository connectRepository(UUID organizationId, UUID workspaceId, String fullName) {
        return connectRepository(organizationId, workspaceId, fullName,
                com.forgeai.sourcecontrol.infrastructure.security.TenantContext.getUserId());
    }

    public Repository connectRepository(UUID organizationId, UUID workspaceId, String fullName, UUID callerUserId) {
        ResolvedRepositoryScope resolved = resolveRepositoryScope(organizationId, workspaceId, callerUserId);
        gitHubAppConfig.requireConfigured();

        if (fullName == null || fullName.isBlank() || !fullName.contains("/")) {
            throw new IllegalArgumentException(
                    "fullName must be in 'owner/repo' format, e.g. 'acme/my-service'");
        }

        UUID targetOrg = resolved.organizationId();
        UUID targetWs = resolved.workspaceId();
        String scope = resolved.scope();

        GitHubInstallation installation = getClaimedInstallation(targetOrg, targetWs, callerUserId);

        // Fetch authoritative metadata from GitHub and verify access
        GitHubRepositoryMetadata ghRepo = gitHubAppClient.getVerifiedRepository(
                installation.getInstallationId(), fullName);

        Repository savedLink = executeInNewTransaction(() -> persistRepositoryLink(
                resolved, installation, ghRepo, fullName));

        return performInitialSync(savedLink, resolved, callerUserId);
    }

    private Repository persistRepositoryLink(
            ResolvedRepositoryScope resolved,
            GitHubInstallation installation,
            GitHubRepositoryMetadata ghRepo,
            String requestedFullName) {
        UUID targetOrg = resolved.organizationId();
        UUID targetWs = resolved.workspaceId();
        String scope = resolved.scope();

        Optional<Repository> existing = repositoryRepository.findByGithubRepoId(ghRepo.id());
        if (existing.isPresent()) {
            Repository existingRepo = existing.get();
            boolean isOwner;
            if (resolved.organizationScoped()) {
                isOwner = targetOrg != null
                        && targetOrg.equals(existingRepo.getOrganizationId())
                        && !"PERSONAL".equalsIgnoreCase(existingRepo.getScope());
            } else {
                boolean samePersonalWorkspace = targetWs != null
                        && targetWs.equals(existingRepo.getWorkspaceId())
                        && existingRepo.getOrganizationId() == null
                        && ("PERSONAL".equalsIgnoreCase(existingRepo.getScope()) || existingRepo.getScope() == null);
                boolean legacyUnassigned = existingRepo.getWorkspaceId() == null
                        && existingRepo.getOrganizationId() == null
                        && existingRepo.getInstallationId() != null
                        && existingRepo.getInstallationId().equals(installation.getInstallationId());
                isOwner = samePersonalWorkspace || legacyUnassigned;
            }
            if (!isOwner) {
                throw new DuplicateResourceException(
                        "Repository '" + requestedFullName + "' (GitHub ID " + ghRepo.id()
                                + ") is already connected to another organization or workspace.");
            }

            existingRepo.setOrganizationId(targetOrg);
            existingRepo.setWorkspaceId(targetWs);
            existingRepo.setScope(scope);
            existingRepo.setName(ghRepo.name());
            existingRepo.setFullName(ghRepo.fullName());
            existingRepo.setDefaultBranch(ghRepo.defaultBranch());
            existingRepo.setIsPrivate(ghRepo.isPrivate());
            existingRepo.setInstallationId(installation.getInstallationId());
            existingRepo.setSyncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.PENDING);
            existingRepo.setLastError(null);
            existingRepo.setUpdatedAt(Instant.now());
            Repository updated = repositoryRepository.save(existingRepo);
            if (updated == null) {
                updated = existingRepo;
            }
            log.info(
                    "[GitHub] Idempotently reconciled repository: id={}, fullName={}, githubRepoId={}, orgId={}, wsId={}, scope={}",
                    updated.getId(), updated.getFullName(), updated.getGithubRepoId(), targetOrg, targetWs, scope);
            return updated;
        }

        Instant now = Instant.now();
        Repository repo = Repository.builder()
                .organizationId(targetOrg)
                .workspaceId(targetWs)
                .scope(scope)
                .installationId(installation.getInstallationId())
                .githubRepoId(ghRepo.id())
                .name(ghRepo.name())
                .fullName(ghRepo.fullName())
                .defaultBranch(ghRepo.defaultBranch())
                .isPrivate(ghRepo.isPrivate())
                .syncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.PENDING)
                .lastSyncedAt(null)
                .lastError(null)
                .createdAt(now)
                .updatedAt(now)
                .build();

        Repository saved = repositoryRepository.save(repo);
        if (saved == null) {
            saved = repo;
        }

        RepositoryConnectedEvent event = RepositoryConnectedEvent.builder()
                .repositoryId(saved.getId())
                .organizationId(targetOrg)
                .workspaceId(targetWs)
                .scope(scope)
                .githubRepoId(saved.getGithubRepoId())
                .fullName(saved.getFullName())
                .defaultBranch(saved.getDefaultBranch())
                .timestamp(now)
                .build();

        outboxService.publish(event, "connect-" + saved.getId(), "Repository", String.valueOf(saved.getId()));
        log.info("[GitHub] Connected repository: id={}, fullName={}, githubRepoId={}, orgId={}, wsId={}, scope={}",
                saved.getId(), saved.getFullName(), saved.getGithubRepoId(), targetOrg, targetWs, scope);
        return saved;
    }

    private Repository performInitialSync(
            Repository saved,
            ResolvedRepositoryScope resolved,
            UUID callerUserId) {
        if (saved.getId() == null) {
            return saved;
        }
        try {
            return executeInNewTransaction(() -> {
                syncCommits(resolved.organizationId(), resolved.workspaceId(), saved.getId(), saved.getDefaultBranch());
                syncPullRequests(resolved.organizationId(), resolved.workspaceId(), saved.getId());
                com.forgeai.sourcecontrol.domain.model.RepositorySyncStatusDTO syncResult = reconcileRepository(
                        resolved.organizationId(), resolved.workspaceId(), saved.getId(), saved.getDefaultBranch());
                Repository latest = getRepository(resolved.organizationId(), resolved.workspaceId(), saved.getId(),
                        callerUserId);
                if (syncResult != null && syncResult.getSyncStatus() != null) {
                    latest.setSyncStatus(syncResult.getSyncStatus());
                    latest.setLastError(syncResult.getLastError());
                    if (syncResult.getLastSyncedAt() != null) {
                        latest.setLastSyncedAt(syncResult.getLastSyncedAt());
                    }
                }
                return latest;
            });
        } catch (com.forgeai.sourcecontrol.infrastructure.github.GitHubRateLimitException rateEx) {
            log.warn("[GitHub] Initial sync deferred (rate limited) for repo {}: {}", saved.getFullName(),
                    rateEx.getMessage());
            return persistInitialSyncOutcome(
                    saved,
                    com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.PENDING,
                    truncateSyncError("Initial sync pending due to GitHub rate limit: " + rateEx.getMessage()));
        } catch (Exception syncEx) {
            log.warn("[GitHub] Initial sync failed for repo {}: {}", saved.getFullName(), syncEx.getMessage());
            return persistInitialSyncOutcome(
                    saved,
                    com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.FAILED,
                    truncateSyncError(
                            syncEx.getMessage() != null ? syncEx.getMessage() : "Initial synchronization failed"));
        }
    }

    private Repository persistInitialSyncOutcome(
            Repository saved,
            com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus status,
            String errorMessage) {
        return executeInNewTransaction(() -> {
            Repository target = (saved.getId() != null
                    ? repositoryRepository.findById(saved.getId()).orElse(saved)
                    : saved);
            target.setSyncStatus(status);
            target.setLastError(errorMessage);
            target.setUpdatedAt(Instant.now());
            Repository persisted = repositoryRepository.save(target);
            return persisted != null ? persisted : target;
        });
    }

    @Transactional
    public void disconnectRepository(UUID organizationId, UUID workspaceId, UUID repositoryId, UUID userId) {
        Repository repo = getRepository(organizationId, workspaceId, repositoryId, userId);
        if (repo == null) {
            throw new ResourceNotFoundException("Repository not found: " + repositoryId);
        }
        commitRepository.deleteAllByRepositoryId(repo.getId());
        pullRequestRepository.deleteAllByRepositoryId(repo.getId());
        repositoryRepository.deleteById(repo.getId());
        log.info("[GitHub] Disconnected repository: id={}, fullName={}, orgId={}, wsId={}",
                repo.getId(), repo.getFullName(), organizationId, workspaceId);
    }

    /**
     * Returns the active claimed installation for this organization or workspace,
     * or throws
     * {@link ResourceNotFoundException} if none exists.
     */
    @Transactional
    public GitHubInstallation getClaimedInstallation(UUID organizationId) {
        return getClaimedInstallation(organizationId, null);
    }

    @Transactional
    public GitHubInstallation getClaimedInstallation(UUID organizationId, UUID workspaceId) {
        return getClaimedInstallation(organizationId, workspaceId,
                com.forgeai.sourcecontrol.infrastructure.security.TenantContext.getUserId());
    }

    @Transactional
    public GitHubInstallation getClaimedInstallation(UUID organizationId, UUID workspaceId, UUID callerUserId) {
        UUID effectiveWsId = resolveEffectiveWorkspaceId(organizationId, workspaceId, callerUserId);
        validateWorkspaceAccess(effectiveWsId, organizationId, callerUserId);
        boolean personalWs = isPersonalWorkspace(effectiveWsId);
        Optional<GitHubInstallation> opt;
        if (organizationId != null && !personalWs) {
            opt = installationRepository.findByOrganizationId(organizationId);
        } else {
            opt = installationRepository.findByWorkspaceId(effectiveWsId)
                    .filter(i -> i.getOrganizationId() == null && "PERSONAL".equalsIgnoreCase(i.getScope()));
            if (opt.isEmpty() && callerUserId != null) {
                opt = findAndBindPersonalInstallation(callerUserId, effectiveWsId);
            }
        }

        if (opt.isEmpty()) {
            opt = installationRepository.findAll().stream()
                    .filter(i -> InstallationStatus.ACTIVE.equals(i.getStatus()))
                    .filter(i -> !QUARANTINE_ORG_ID.equals(i.getOrganizationId()))
                    .filter(i -> callerUserId != null && callerUserId.equals(i.getClaimedByUserId()))
                    .findFirst();
            if (opt.isPresent() && (organizationId == null || personalWs)
                    && !"PERSONAL".equalsIgnoreCase(opt.get().getScope())) {
                GitHubInstallation inst = opt.get();
                inst.setWorkspaceId(effectiveWsId);
                inst.setOrganizationId(null);
                inst.setScope("PERSONAL");
                inst.setUpdatedAt(Instant.now());
                opt = Optional.of(installationRepository.save(inst));
            }
            if (opt.isEmpty() && gitHubAppConfig.isConfigured() && callerUserId != null) {
                try {
                    List<GitHubInstallationDetails> appInstalls = gitHubAppClient.listAppInstallations();
                    GitHubInstallationDetails matched = null;
                    if (identityServiceClient != null) {
                        var profileOpt = identityServiceClient.getUserGitHubProfile(callerUserId);
                        if (profileOpt.isPresent() && profileOpt.get().connected()) {
                            String login = profileOpt.get().githubLogin();
                            Long ghId = profileOpt.get().githubUserId();
                            for (GitHubInstallationDetails d : appInstalls) {
                                if ((login != null && login.equalsIgnoreCase(d.accountLogin()))
                                        || (ghId != null && ghId.equals(d.accountId()))) {
                                    matched = d;
                                    break;
                                }
                            }
                        }
                    }
                    if (matched != null && discoveryService != null) {
                        GitHubInstallation claimed = discoveryService.validateAndAssociate(callerUserId, effectiveWsId,
                                organizationId, matched.id());
                        opt = Optional.of(claimed);
                    }
                } catch (Exception e) {
                    log.debug("Auto-claim during getClaimedInstallation skipped: {}", e.getMessage());
                }
            }
        }

        return opt.filter(i -> InstallationStatus.ACTIVE.equals(i.getStatus()))
                .filter(i -> !QUARANTINE_ORG_ID.equals(i.getOrganizationId()))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No active GitHub App installation found for this tenant. " +
                                "Install the ForgeAI GitHub App and claim the installation first."));
    }

    private Optional<GitHubInstallation> findAndBindPersonalInstallation(UUID callerUserId, UUID effectiveWsId) {
        if (identityServiceClient == null)
            return Optional.empty();
        try {
            var profileOpt = identityServiceClient.getUserGitHubProfile(callerUserId);
            if (profileOpt.isPresent() && profileOpt.get().connected()) {
                String login = profileOpt.get().githubLogin();
                Long ghId = profileOpt.get().githubUserId();
                List<GitHubInstallation> matching = new java.util.ArrayList<>();
                if (ghId != null) {
                    installationRepository.findByAccountId(ghId).ifPresent(matching::add);
                }
                if (login != null) {
                    matching.addAll(installationRepository.findByAccountLogin(login));
                }
                for (GitHubInstallation inst : matching) {
                    if (InstallationStatus.ACTIVE.equals(inst.getStatus())) {
                        inst.setWorkspaceId(effectiveWsId);
                        inst.setOrganizationId(null);
                        inst.setScope("PERSONAL");
                        inst.setClaimedByUserId(callerUserId);
                        inst.setUpdatedAt(Instant.now());
                        inst.setLastSyncedAt(Instant.now());
                        GitHubInstallation saved = installationRepository.save(inst);
                        log.info("[GitHub] Auto-associated personal installation {} to personal workspace {}",
                                inst.getInstallationId(), effectiveWsId);
                        return Optional.of(saved);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[GitHub] Could not auto-resolve personal installation for user {}: {}", callerUserId,
                    e.getMessage());
        }
        return Optional.empty();
    }

    // -------------------------------------------------------------------------
    // Synchronization & Reconciliation
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public com.forgeai.sourcecontrol.domain.model.RepositorySyncStatusDTO getSyncStatus(UUID organizationId,
            UUID repositoryId) {
        return getSyncStatus(organizationId, null, repositoryId);
    }

    @Transactional(readOnly = true)
    public com.forgeai.sourcecontrol.domain.model.RepositorySyncStatusDTO getSyncStatus(
            UUID organizationId, UUID workspaceId, UUID repositoryId) {
        requireTenantOrWorkspace(organizationId, workspaceId);
        Repository repo = getRepository(organizationId, workspaceId, repositoryId);
        return buildSyncStatusDto(repo, null, null, null);
    }

    private com.forgeai.sourcecontrol.domain.model.RepositorySyncStatusDTO buildSyncStatusDto(
            Repository repo,
            String explicitOutcome,
            Long retryAfterSeconds,
            Instant rateLimitResetAt) {
        com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus status = repo.getSyncStatus();
        if (status == null) {
            status = com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.SYNCED;
        }

        if (status != com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.SYNCING &&
                status != com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.FAILED &&
                status != com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.PENDING) {
            if (repo.getLatestObservedSha() != null &&
                    !repo.getLatestObservedSha().isBlank() &&
                    !repo.getLatestObservedSha().equals(repo.getLatestIndexedSha())) {
                status = com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.STALE;
            }
        }

        String syncOutcome = explicitOutcome;
        if (syncOutcome == null || syncOutcome.isBlank()) {
            syncOutcome = switch (status) {
                case SYNCED -> "COMPLETED";
                case FAILED, INACCESSIBLE, DISCONNECTED -> "FAILED";
                case PENDING, SYNCING, STALE -> "PENDING";
            };
        }

        return com.forgeai.sourcecontrol.domain.model.RepositorySyncStatusDTO.builder()
                .repositoryId(repo.getId())
                .organizationId(repo.getOrganizationId())
                .repositoryFullName(repo.getFullName())
                .defaultBranch(repo.getDefaultBranch())
                .isPrivate(repo.getIsPrivate())
                .currentGithubHead(repo.getLatestObservedSha())
                .indexedHead(repo.getLatestIndexedSha())
                .latestObservedSha(repo.getLatestObservedSha())
                .latestIndexedSha(repo.getLatestIndexedSha())
                .syncStatus(status)
                .syncOutcome(syncOutcome)
                .lastSyncedAt(repo.getLastSyncedAt())
                .lastError(repo.getLastError())
                .retryAfterSeconds(retryAfterSeconds)
                .rateLimitResetAt(rateLimitResetAt)
                .build();
    }

    @Transactional
    public com.forgeai.sourcecontrol.domain.model.RepositorySyncStatusDTO reconcileRepository(UUID organizationId,
            UUID repositoryId) {
        return reconcileRepository(organizationId, null, repositoryId, null);
    }

    @Transactional
    public com.forgeai.sourcecontrol.domain.model.RepositorySyncStatusDTO reconcileRepository(
            UUID organizationId, UUID workspaceId, UUID repositoryId) {
        return reconcileRepository(organizationId, workspaceId, repositoryId, null);
    }

    @Transactional
    public com.forgeai.sourcecontrol.domain.model.RepositorySyncStatusDTO reconcileRepository(
            UUID organizationId, UUID workspaceId, UUID repositoryId, String targetBranch) {
        requireTenantOrWorkspace(organizationId, workspaceId);
        Repository repo = getRepository(organizationId, workspaceId, repositoryId);

        if (!gitHubAppConfig.isConfigured()) {
            return saveUnverifiedReconcileOutcome(
                    repo,
                    "NOT_QUERIED",
                    null,
                    null,
                    "Synchronization unverified: GitHub App is not configured.");
        }
        if (repo.getInstallationId() == null || repo.getInstallationId() <= 0) {
            return saveUnverifiedReconcileOutcome(
                    repo,
                    "NOT_QUERIED",
                    null,
                    null,
                    "Synchronization unverified: repository is not linked to an active GitHub App installation.");
        }

        // Refresh authoritative repository metadata & visibility from GitHub before
        // checking HEAD.
        try {
            GitHubRepositoryMetadata verifiedMeta = fetchAuthoritativeMetadataForReconcile(repo);
            if (verifiedMeta == null) {
                repo.setSyncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.FAILED);
                repo.setLastError(truncateSyncError(
                        "Failed to refresh repository visibility from GitHub for " + repo.getFullName() + "."));
                repo.setUpdatedAt(Instant.now());
                repositoryRepository.save(repo);
                return buildSyncStatusDto(repo, "FAILED", null, null);
            }
            if (repo.getGithubRepoId() != null && repo.getGithubRepoId() > 0
                    && verifiedMeta.id() != null && verifiedMeta.id() > 0
                    && !Objects.equals(repo.getGithubRepoId(), verifiedMeta.id())) {
                repo.setSyncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.FAILED);
                repo.setLastError(truncateSyncError(
                        "GitHub repository ID mismatch for " + repo.getFullName()
                                + " (expected ID " + repo.getGithubRepoId()
                                + ", verified " + verifiedMeta.id() + "). Visibility and sync state preserved."));
                repo.setUpdatedAt(Instant.now());
                repositoryRepository.save(repo);
                return buildSyncStatusDto(repo, "FAILED", null, null);
            }
            if (verifiedMeta.isPrivate() != null) {
                repo.setIsPrivate(verifiedMeta.isPrivate());
            }
            if (verifiedMeta.name() != null && !verifiedMeta.name().isBlank()) {
                repo.setName(verifiedMeta.name());
            }
            if (verifiedMeta.fullName() != null && !verifiedMeta.fullName().isBlank()) {
                repo.setFullName(verifiedMeta.fullName());
            }
            if (verifiedMeta.defaultBranch() != null && !verifiedMeta.defaultBranch().isBlank()) {
                repo.setDefaultBranch(verifiedMeta.defaultBranch());
            }
        } catch (com.forgeai.sourcecontrol.infrastructure.github.GitHubRateLimitException rateEx) {
            String reason = rateEx.getMessage() != null && !rateEx.getMessage().isBlank()
                    ? rateEx.getMessage()
                    : "GitHub API rate limit exceeded";
            return saveUnverifiedReconcileOutcome(
                    repo,
                    "RATE_LIMITED",
                    rateEx.getRetryAfterSeconds(),
                    toResetInstant(rateEx.getResetTimestamp()),
                    "Metadata refresh deferred (GitHub rate limit): " + reason);
        } catch (Exception ex) {
            String reason = ex.getMessage() != null && !ex.getMessage().isBlank()
                    ? ex.getMessage()
                    : ex.getClass().getSimpleName();
            repo.setSyncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.FAILED);
            repo.setLastError(truncateSyncError(
                    "Failed to refresh repository visibility from GitHub: " + reason));
            repo.setUpdatedAt(Instant.now());
            repositoryRepository.save(repo);
            return buildSyncStatusDto(repo, "FAILED", null, null);
        }

        String effectiveBranch = (targetBranch != null && !targetBranch.isBlank())
                ? targetBranch.trim()
                : (repo.getDefaultBranch() != null ? repo.getDefaultBranch() : "main");

        RemoteHeadLookupResult headLookup = resolveRemoteHead(repo, effectiveBranch);
        if (headLookup.status() == RemoteHeadLookupStatus.NOT_QUERIED) {
            return saveUnverifiedReconcileOutcome(
                    repo,
                    "NOT_QUERIED",
                    null,
                    null,
                    headLookup.errorMessage() != null
                            ? headLookup.errorMessage()
                            : "Synchronization unverified: remote GitHub state was not queried.");
        }
        if (headLookup.status() == RemoteHeadLookupStatus.RATE_LIMITED) {
            return saveUnverifiedReconcileOutcome(
                    repo,
                    "RATE_LIMITED",
                    headLookup.retryAfterSeconds(),
                    headLookup.rateLimitResetAt(),
                    headLookup.errorMessage());
        }
        if (headLookup.status() == RemoteHeadLookupStatus.FAILED) {
            repo.setSyncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.FAILED);
            repo.setLastError(truncateSyncError(headLookup.errorMessage()));
            repo.setUpdatedAt(Instant.now());
            repositoryRepository.save(repo);
            return buildSyncStatusDto(repo, "FAILED", null, null);
        }

        String currentHead = switch (headLookup.status()) {
            case RESOLVED -> {
                repo.setLatestObservedSha(headLookup.headSha());
                yield headLookup.headSha();
            }
            case CONFIRMED_EMPTY -> null;
            case NOT_QUERIED -> repo.getLatestObservedSha();
            case RATE_LIMITED, FAILED -> null;
        };

        if (currentHead != null && !currentHead.isBlank()) {
            final String finalHead = currentHead;
            boolean branchTargetExplicit = (targetBranch != null && !targetBranch.isBlank());
            if (!currentHead.equals(repo.getLatestIndexedSha()) || branchTargetExplicit) {
                repo.setSyncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.SYNCING);
                repositoryRepository.save(repo);

                boolean syncSuccess = true;
                String syncFailureDetail = null;
                if (aiServiceClient != null) {
                    UUID tenantId = repo.getOrganizationId() != null ? repo.getOrganizationId() : repo.getWorkspaceId();
                    Optional<GitHubAppClient.GitHubCommitDetail> commitDetailOpt = Optional.empty();
                    if (gitHubAppConfig.isConfigured() && repo.getInstallationId() != null
                            && repo.getInstallationId() > 0) {
                        try {
                            commitDetailOpt = gitHubAppClient.getCommitDetail(repo.getInstallationId(),
                                    repo.getFullName(), finalHead);
                        } catch (com.forgeai.sourcecontrol.infrastructure.github.GitHubRateLimitException rateEx) {
                            String reason = rateEx.getMessage() != null && !rateEx.getMessage().isBlank()
                                    ? rateEx.getMessage()
                                    : "GitHub API rate limit exceeded";
                            return saveUnverifiedReconcileOutcome(
                                    repo,
                                    "RATE_LIMITED",
                                    rateEx.getRetryAfterSeconds(),
                                    toResetInstant(rateEx.getResetTimestamp()),
                                    "Commit indexing deferred (GitHub rate limit): " + reason);
                        } catch (Exception ex) {
                            log.warn("[GitHub] Could not fetch commit detail for {}@{}: {}", repo.getFullName(),
                                    finalHead, ex.getMessage());
                        }
                    }

                    try {
                        if (commitDetailOpt.isPresent()) {
                            var commitDetail = commitDetailOpt.get();
                            // Upsert Commit record into commitRepository
                            Commit c = commitRepository.findByRepositoryIdAndSha(repo.getId(), finalHead)
                                    .orElseGet(() -> Commit.builder()
                                            .id(UUID.randomUUID())
                                            .organizationId(repo.getOrganizationId())
                                            .workspaceId(repo.getWorkspaceId())
                                            .repositoryId(repo.getId())
                                            .sha(finalHead)
                                            .createdAt(Instant.now())
                                            .build());
                            c.setMessage(commitDetail.message());
                            c.setAuthorName(commitDetail.authorName());
                            c.setAuthorEmail(commitDetail.authorEmail());
                            c.setCommittedAt(commitDetail.committedAt());
                            commitRepository.save(c);

                            List<AiServiceClient.ChangedFilePayload> changedFiles = new ArrayList<>();
                            int count = 0;
                            for (var file : commitDetail.files()) {
                                if (count >= 15)
                                    break;
                                String status = file.status() != null ? file.status() : "modified";
                                String content = "";
                                if (!"removed".equalsIgnoreCase(status)) {
                                    try {
                                        content = gitHubAppClient
                                                .getFileContent(repo.getInstallationId(), repo.getFullName(),
                                                        file.filename(),
                                                        finalHead)
                                                .orElse(file.patch() != null ? file.patch() : "");
                                    } catch (com.forgeai.sourcecontrol.infrastructure.github.GitHubRateLimitException rateEx) {
                                        String reason = rateEx.getMessage() != null && !rateEx.getMessage().isBlank()
                                                ? rateEx.getMessage()
                                                : "GitHub API rate limit exceeded";
                                        return saveUnverifiedReconcileOutcome(
                                                repo,
                                                "RATE_LIMITED",
                                                rateEx.getRetryAfterSeconds(),
                                                toResetInstant(rateEx.getResetTimestamp()),
                                                "File content fetch deferred (GitHub rate limit): " + reason);
                                    } catch (Exception ex) {
                                        log.debug(
                                                "[Reconcile] Could not fetch raw content for file {}, using patch fallback: {}",
                                                file.filename(), ex.getMessage());
                                        content = file.patch() != null ? file.patch() : "";
                                    }
                                }
                                changedFiles
                                        .add(new AiServiceClient.ChangedFilePayload(file.filename(), status, content));
                                count++;
                            }

                            syncSuccess = aiServiceClient.syncPush(
                                    tenantId,
                                    repo.getId(),
                                    finalHead,
                                    "refs/heads/" + effectiveBranch,
                                    changedFiles,
                                    commitDetail.authorName(),
                                    commitDetail.authorEmail(),
                                    commitDetail.message());
                        } else {
                            syncSuccess = aiServiceClient.syncPush(
                                    tenantId,
                                    repo.getId(),
                                    finalHead,
                                    "refs/heads/" + effectiveBranch,
                                    java.util.List.of());
                        }
                    } catch (Exception aiEx) {
                        log.warn("[Reconcile] AI sync failed for {}@{}: {}", repo.getFullName(), finalHead,
                                aiEx.getMessage());
                        syncSuccess = false;
                        syncFailureDetail = aiEx.getMessage();
                    }
                }

                if (syncSuccess) {
                    repo.setLatestIndexedSha(currentHead);
                    repo.setSyncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.SYNCED);
                    repo.setLastSyncedAt(Instant.now());
                    repo.setLastError(null);
                } else {
                    repo.setSyncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.FAILED);
                    repo.setLastError(truncateSyncError(
                            syncFailureDetail != null && !syncFailureDetail.isBlank()
                                    ? "Reconciliation failed for commit " + currentHead + ": " + syncFailureDetail
                                    : "Reconciliation failed for commit " + currentHead));
                }
            } else {
                repo.setSyncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.SYNCED);
                repo.setLastSyncedAt(Instant.now());
                repo.setLastError(null);
            }
        } else if (headLookup.status() == RemoteHeadLookupStatus.CONFIRMED_EMPTY) {
            repo.setSyncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.SYNCED);
            repo.setLastSyncedAt(Instant.now());
            repo.setLastError(null);
        } else {
            return saveUnverifiedReconcileOutcome(
                    repo,
                    "NOT_QUERIED",
                    null,
                    null,
                    "Synchronization unverified: remote GitHub state was not confirmed.");
        }

        repositoryRepository.save(repo);

        if (gitHubAppConfig.isConfigured() && repo.getInstallationId() != null && repo.getInstallationId() > 0
                && workflowRunTestingServiceForwarder != null) {
            try {
                var runs = gitHubAppClient.listWorkflowRuns(repo.getInstallationId(), repo.getFullName(), 5);
                for (var r : runs) {
                    String scope = repo.getScope() != null ? repo.getScope()
                            : (repo.getOrganizationId() != null ? "ORGANIZATION" : "PERSONAL");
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
                            .timestamp(Instant.now())
                            .build();
                    workflowRunTestingServiceForwarder.onEventEnvelope(
                            com.forgeai.sourcecontrol.domain.event.EventEnvelope.from(event, "reconcile-" + r.id(),
                                    "WorkflowRun", String.valueOf(r.id())));
                }
            } catch (Exception ex) {
                log.debug("[Reconcile] Could not query/forward workflow runs for repo {}: {}", repo.getFullName(),
                        ex.getMessage());
            }
        }

        if (governanceService != null) {
            governanceService.syncGovernanceBestEffort(repo);
        }

        return getSyncStatus(organizationId, workspaceId, repositoryId);
    }

    @Transactional(readOnly = true)
    public String getFileContent(UUID organizationId, UUID workspaceId, UUID repositoryId, String path, String ref) {
        requireTenantOrWorkspace(organizationId, workspaceId);
        Repository repo = getRepository(organizationId, workspaceId, repositoryId);
        if (gitHubAppConfig.isConfigured() && repo.getInstallationId() != null && repo.getInstallationId() > 0) {
            String targetRef = (ref != null && !ref.isBlank()) ? ref : repo.getDefaultBranch();
            return gitHubAppClient.getFileContent(repo.getInstallationId(), repo.getFullName(), path, targetRef)
                    .orElseThrow(() -> new ResourceNotFoundException("File not found at path: " + path));
        }
        throw new ResourceNotFoundException("GitHub App not configured or repository not linked to installation");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private GitHubRepositoryMetadata fetchAuthoritativeMetadataForReconcile(Repository repo) {
        try {
            return gitHubAppClient.getVerifiedRepository(repo.getInstallationId(), repo.getFullName());
        } catch (com.forgeai.sourcecontrol.infrastructure.github.GitHubAccessDeniedException deniedEx) {
            if (repo.getGithubRepoId() != null && repo.getGithubRepoId() > 0) {
                try {
                    GitHubRepositoryMetadata byId = gitHubAppClient.getVerifiedRepositoryById(
                            repo.getInstallationId(), repo.getGithubRepoId());
                    if (byId != null) {
                        return byId;
                    }
                } catch (com.forgeai.sourcecontrol.infrastructure.github.GitHubRateLimitException rateEx) {
                    throw rateEx;
                } catch (Exception ignoredById) {
                    // Preserve original access denial reason if lookup by ID also fails
                }
            }
            throw deniedEx;
        }
    }

    private static Instant toResetInstant(Long resetEpochSeconds) {
        return resetEpochSeconds != null && resetEpochSeconds > 0
                ? Instant.ofEpochSecond(resetEpochSeconds)
                : null;
    }

    private enum RemoteHeadLookupStatus {
        RESOLVED,
        CONFIRMED_EMPTY,
        RATE_LIMITED,
        FAILED,
        NOT_QUERIED
    }

    private record RemoteHeadLookupResult(
            RemoteHeadLookupStatus status,
            String headSha,
            String errorMessage,
            Long retryAfterSeconds,
            Instant rateLimitResetAt) {
        static RemoteHeadLookupResult resolved(String headSha) {
            return new RemoteHeadLookupResult(RemoteHeadLookupStatus.RESOLVED, headSha, null, null, null);
        }

        static RemoteHeadLookupResult confirmedEmpty() {
            return new RemoteHeadLookupResult(RemoteHeadLookupStatus.CONFIRMED_EMPTY, null, null, null, null);
        }

        static RemoteHeadLookupResult rateLimited(String message, Long retryAfterSeconds, Instant resetAt) {
            return new RemoteHeadLookupResult(
                    RemoteHeadLookupStatus.RATE_LIMITED, null, message, retryAfterSeconds, resetAt);
        }

        static RemoteHeadLookupResult failed(String message) {
            return new RemoteHeadLookupResult(RemoteHeadLookupStatus.FAILED, null, message, null, null);
        }

        static RemoteHeadLookupResult notQueried(String reason) {
            return new RemoteHeadLookupResult(RemoteHeadLookupStatus.NOT_QUERIED, null, reason, null, null);
        }
    }

    private com.forgeai.sourcecontrol.domain.model.RepositorySyncStatusDTO saveUnverifiedReconcileOutcome(
            Repository repo,
            String explicitOutcome,
            Long retryAfterSeconds,
            Instant rateLimitResetAt,
            String reason) {
        repo.setSyncStatus(com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus.PENDING);
        repo.setLastError(truncateSyncError(reason));
        repo.setUpdatedAt(Instant.now());
        repositoryRepository.save(repo);
        return buildSyncStatusDto(repo, explicitOutcome, retryAfterSeconds, rateLimitResetAt);
    }

    private RemoteHeadLookupResult resolveRemoteHead(Repository repo, String effectiveBranch) {
        if (!gitHubAppConfig.isConfigured()) {
            return RemoteHeadLookupResult.notQueried(
                    "Synchronization unverified: GitHub App is not configured.");
        }
        if (repo.getInstallationId() == null || repo.getInstallationId() <= 0) {
            return RemoteHeadLookupResult.notQueried(
                    "Synchronization unverified: repository is not linked to an active GitHub App installation.");
        }
        try {
            var branches = gitHubAppClient.listBranches(repo.getInstallationId(), repo.getFullName());
            if (branches == null) {
                return RemoteHeadLookupResult
                        .failed("GitHub branch lookup returned no response for " + repo.getFullName());
            }
            for (var b : branches) {
                if (effectiveBranch.equals(b.name()) && b.commitSha() != null && !b.commitSha().isBlank()) {
                    return RemoteHeadLookupResult.resolved(b.commitSha());
                }
            }
            try {
                var commits = gitHubAppClient.listCommits(repo.getInstallationId(), repo.getFullName(), effectiveBranch,
                        1);
                if (commits == null) {
                    return RemoteHeadLookupResult
                            .failed("GitHub commit lookup returned no response for " + repo.getFullName());
                }
                if (!commits.isEmpty() && commits.get(0).sha() != null && !commits.get(0).sha().isBlank()) {
                    return RemoteHeadLookupResult.resolved(commits.get(0).sha());
                }
            } catch (com.forgeai.sourcecontrol.infrastructure.github.GitHubRateLimitException rateEx) {
                throw rateEx;
            } catch (com.forgeai.sourcecontrol.infrastructure.github.GitHubAccessDeniedException deniedEx) {
                throw deniedEx;
            } catch (com.forgeai.sourcecontrol.infrastructure.github.GitHubApiException apiEx) {
                String msg = apiEx.getMessage() != null ? apiEx.getMessage().toLowerCase(Locale.ROOT) : "";
                if (branches.isEmpty() && msg.contains("git repository is empty")) {
                    return RemoteHeadLookupResult.confirmedEmpty();
                }
                throw apiEx;
            }
            if (branches.isEmpty()) {
                return RemoteHeadLookupResult.confirmedEmpty();
            }
            return RemoteHeadLookupResult.failed(
                    "Branch '" + effectiveBranch + "' was not found or has no commits in " + repo.getFullName());
        } catch (com.forgeai.sourcecontrol.infrastructure.github.GitHubRateLimitException rateEx) {
            log.warn("[GitHub] Rate limited querying remote HEAD during reconciliation for repo {} (branch {}): {}",
                    repo.getFullName(), effectiveBranch, rateEx.getMessage());
            String reason = rateEx.getMessage() != null && !rateEx.getMessage().isBlank()
                    ? rateEx.getMessage()
                    : "GitHub API rate limit exceeded";
            return RemoteHeadLookupResult.rateLimited(
                    "Remote HEAD lookup deferred (GitHub rate limit): " + reason,
                    rateEx.getRetryAfterSeconds(),
                    toResetInstant(rateEx.getResetTimestamp()));
        } catch (Exception e) {
            log.warn("[GitHub] Failed to query remote HEAD during reconciliation for repo {} (branch {}): {}",
                    repo.getFullName(), effectiveBranch, e.getMessage());
            String reason = e.getMessage() != null && !e.getMessage().isBlank()
                    ? e.getMessage()
                    : e.getClass().getSimpleName();
            return RemoteHeadLookupResult.failed(
                    "Failed to query remote HEAD for branch '" + effectiveBranch + "': " + reason);
        }
    }

    private record ResolvedRepositoryScope(
            UUID organizationId,
            UUID workspaceId,
            String scope,
            boolean organizationScoped) {
    }

    private ResolvedRepositoryScope resolveRepositoryScope(UUID organizationId, UUID workspaceId, UUID callerUserId) {
        UUID effectiveWsId = resolveEffectiveWorkspaceId(organizationId, workspaceId, callerUserId);
        validateWorkspaceAccess(effectiveWsId, organizationId, callerUserId);
        boolean orgScoped = organizationId != null && !isPersonalWorkspace(effectiveWsId);
        if (orgScoped) {
            return new ResolvedRepositoryScope(organizationId, organizationId, "ORGANIZATION", true);
        }
        return new ResolvedRepositoryScope(null, effectiveWsId, "PERSONAL", false);
    }

    private <T> T executeInNewTransaction(java.util.function.Supplier<T> action) {
        if (transactionManager == null) {
            return action.get();
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template.execute(status -> action.get());
    }

    private static String truncateSyncError(String message) {
        if (message == null || message.isBlank()) {
            return "Synchronization failed";
        }
        String trimmed = message.trim();
        return trimmed.length() > 1000 ? trimmed.substring(0, 1000) : trimmed;
    }

    private void requireTenant(UUID organizationId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Organization ID must be provided via tenant context");
        }
    }

    private boolean isPersonalWorkspace(UUID workspaceId) {
        if (workspaceId == null || workspaceRepository == null) {
            return false;
        }
        return workspaceRepository.findById(workspaceId)
                .map(ws -> "PERSONAL".equalsIgnoreCase(ws.getType()))
                .orElse(false);
    }

    private UUID resolveEffectiveWorkspaceId(UUID organizationId, UUID workspaceId) {
        return resolveEffectiveWorkspaceId(
                organizationId,
                workspaceId,
                com.forgeai.sourcecontrol.infrastructure.security.TenantContext.getUserId());
    }

    private UUID resolveEffectiveWorkspaceId(UUID organizationId, UUID workspaceId, UUID callerUserId) {
        String scope = com.forgeai.sourcecontrol.infrastructure.security.TenantContext.getWorkspaceScope();
        if (organizationId != null) {
            if (workspaceId != null) {
                if (workspaceRepository != null) {
                    var wsOpt = workspaceRepository.findById(workspaceId);
                    if (wsOpt.isPresent()) {
                        var ws = wsOpt.get();
                        if (ws.getOrganizationId() != null && !organizationId.equals(ws.getOrganizationId())) {
                            throw new IllegalArgumentException(
                                    "Organization context " + organizationId + " does not match workspace context "
                                            + workspaceId);
                        }
                        if ("PERSONAL".equalsIgnoreCase(ws.getType()) && !organizationId.equals(workspaceId)) {
                            throw new IllegalArgumentException(
                                    "Organization context " + organizationId + " does not match workspace context "
                                            + workspaceId);
                        }
                    } else if (!organizationId.equals(workspaceId)) {
                        throw new IllegalArgumentException(
                                "Organization context " + organizationId + " does not match workspace context "
                                        + workspaceId);
                    }
                } else if (!organizationId.equals(workspaceId)) {
                    throw new IllegalArgumentException(
                            "Organization context " + organizationId + " does not match workspace context "
                                    + workspaceId);
                }
            }
            if (isPersonalWorkspace(workspaceId)) {
                return workspaceId;
            }
            if (!isPersonalWorkspace(workspaceId) || "ORGANIZATION".equalsIgnoreCase(scope)) {
                return organizationId;
            }
            return workspaceId != null ? workspaceId : organizationId;
        }
        if (workspaceId != null) {
            return workspaceId;
        }
        UUID effectiveUserId = callerUserId != null
                ? callerUserId
                : com.forgeai.sourcecontrol.infrastructure.security.TenantContext.getUserId();
        if (effectiveUserId != null && workspaceRepository != null) {
            var personalWs = workspaceRepository.findByOwnerUserIdAndType(effectiveUserId, "PERSONAL");
            if (personalWs.isPresent()) {
                return personalWs.get().getId();
            }
        }
        throw new IllegalArgumentException("Either organization ID or workspace ID must be provided");
    }

    private void requireTenantOrWorkspace(UUID organizationId, UUID workspaceId) {
        resolveEffectiveWorkspaceId(organizationId, workspaceId);
    }

    private void validateWorkspaceAccess(UUID workspaceId, UUID organizationId, UUID callerUserId) {
        if (workspaceId == null || workspaceRepository == null) {
            return;
        }
        workspaceRepository.findById(workspaceId).ifPresent(ws -> {
            if ("PERSONAL".equalsIgnoreCase(ws.getType()) || organizationId == null) {
                if (callerUserId != null && !callerUserId.equals(ws.getOwnerUserId())) {
                    throw new GitHubAccessDeniedException("Access denied: You do not own this personal workspace");
                }
            }
        });
    }
}
