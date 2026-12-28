package com.forgeai.sourcecontrol.application.service;

import com.forgeai.sourcecontrol.application.dto.InstallationCandidateDto;
import com.forgeai.sourcecontrol.application.dto.InstallationDiscoveryResponse;
import com.forgeai.sourcecontrol.domain.event.RepositoryConnectedEvent;
import com.forgeai.sourcecontrol.domain.model.GitHubInstallation;
import com.forgeai.sourcecontrol.domain.model.InstallationStatus;
import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.model.RepositorySyncStatus;
import com.forgeai.sourcecontrol.domain.repository.GitHubInstallationRepository;
import com.forgeai.sourcecontrol.domain.repository.RepositoryRepository;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAccessDeniedException;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppClient;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppConfig;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubInstallationDetails;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubRepositoryMetadata;
import com.forgeai.sourcecontrol.infrastructure.identity.IdentityServiceClient;
import com.forgeai.sourcecontrol.infrastructure.metrics.InstallationTelemetryReconciler;
import com.forgeai.sourcecontrol.infrastructure.outbox.OutboxService;
import com.forgeai.sourcecontrol.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Core service for automatic GitHub App installation discovery, verification,
 * and workspace onboarding.
 *
 * <p>Key architectural guarantees:
 * <ul>
 *   <li>The user NEVER manually inputs an installation ID.</li>
 *   <li>Discovery sources: Webhooks, Setup URL callbacks, and GitHub App discovery APIs.</li>
 *   <li>Strict spoofing defense: Setup URL installation IDs are verified against GitHub API
 *       and authenticated user identity before association.</li>
 *   <li>Multi-tenant isolation: Users cannot claim installations belonging to other users or orgs.</li>
 *   <li>Short-lived access tokens generated dynamically; tokens never persist or leave backend.</li>
 * </ul>
 */
@Slf4j
@Service
public class GitHubInstallationDiscoveryService {

    private final GitHubAppClient gitHubAppClient;
    private final GitHubAppConfig gitHubAppConfig;
    private final GitHubInstallationRepository installationRepository;
    private final RepositoryRepository repositoryRepository;
    private final SpringDataWorkspaceRepository workspaceRepository;
    private final IdentityServiceClient identityServiceClient;
    private final OutboxService outboxService;
    private final InstallationTelemetryReconciler telemetryReconciler;
    private final com.forgeai.sourcecontrol.infrastructure.metrics.SourceControlMetrics metrics;

    public GitHubInstallationDiscoveryService(
            GitHubAppClient gitHubAppClient,
            GitHubAppConfig gitHubAppConfig,
            GitHubInstallationRepository installationRepository,
            RepositoryRepository repositoryRepository,
            SpringDataWorkspaceRepository workspaceRepository,
            IdentityServiceClient identityServiceClient,
            OutboxService outboxService,
            InstallationTelemetryReconciler telemetryReconciler) {
        this(gitHubAppClient, gitHubAppConfig, installationRepository, repositoryRepository, workspaceRepository, identityServiceClient, outboxService, telemetryReconciler, null);
    }

    @Autowired
    public GitHubInstallationDiscoveryService(
            GitHubAppClient gitHubAppClient,
            GitHubAppConfig gitHubAppConfig,
            GitHubInstallationRepository installationRepository,
            RepositoryRepository repositoryRepository,
            @Autowired(required = false) SpringDataWorkspaceRepository workspaceRepository,
            IdentityServiceClient identityServiceClient,
            OutboxService outboxService,
            @Autowired(required = false) InstallationTelemetryReconciler telemetryReconciler,
            @Autowired(required = false) com.forgeai.sourcecontrol.infrastructure.metrics.SourceControlMetrics metrics) {
        this.gitHubAppClient = gitHubAppClient;
        this.gitHubAppConfig = gitHubAppConfig;
        this.installationRepository = installationRepository;
        this.repositoryRepository = repositoryRepository;
        this.workspaceRepository = workspaceRepository;
        this.identityServiceClient = identityServiceClient;
        this.outboxService = outboxService;
        this.telemetryReconciler = telemetryReconciler;
        this.metrics = metrics;
    }

    /**
     * Automatically discovers available GitHub App installations for the caller and active workspace.
     */
    @Transactional(readOnly = true)
    public InstallationDiscoveryResponse discoverInstallations(
            UUID callerUserId,
            UUID workspaceId,
            UUID organizationId) {

        UUID effectiveWsId = resolveEffectiveWorkspaceId(organizationId, workspaceId);
        validateWorkspaceAccess(effectiveWsId, organizationId, callerUserId);

        // 1. Check if workspace already has an active claimed installation
        Optional<GitHubInstallation> currentOpt = organizationId != null
                ? installationRepository.findByOrganizationId(organizationId)
                : installationRepository.findByWorkspaceId(effectiveWsId);

        GitHubInstallation currentInstallation = currentOpt.orElse(null);

        // 2. Resolve caller's GitHub Identity
        Optional<IdentityServiceClient.UserGitHubProfile> profileOpt = Optional.empty();
        if (callerUserId != null) {
            profileOpt = identityServiceClient.getUserGitHubProfile(callerUserId);
        }

        boolean gitHubConnected = profileOpt.map(IdentityServiceClient.UserGitHubProfile::connected).orElse(false);
        String userGitHubLogin = profileOpt.map(IdentityServiceClient.UserGitHubProfile::githubLogin).orElse(null);
        Long userGitHubId = profileOpt.map(IdentityServiceClient.UserGitHubProfile::githubUserId).orElse(null);

        // 3. Discover candidates
        List<InstallationCandidateDto> candidates = new ArrayList<>();
        boolean isPersonal = organizationId == null;

        if (isPersonal && gitHubConnected && userGitHubLogin != null) {
            // Check local DB first for installations matching this user's account
            List<GitHubInstallation> matchingDbInstalls = new ArrayList<>();
            java.util.Set<Long> seenInstallationIds = new java.util.HashSet<>();
            if (userGitHubId != null) {
                installationRepository.findByAccountId(userGitHubId).ifPresent(inst -> {
                    if (seenInstallationIds.add(inst.getInstallationId())) {
                        matchingDbInstalls.add(inst);
                    }
                });
            }
            for (GitHubInstallation inst : installationRepository.findByAccountLogin(userGitHubLogin)) {
                if (seenInstallationIds.add(inst.getInstallationId())) {
                    matchingDbInstalls.add(inst);
                }
            }

            UUID QUARANTINE_ORG_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");
            for (GitHubInstallation inst : matchingDbInstalls) {
                boolean alreadyAssociated = (inst.getWorkspaceId() != null
                        && !inst.getWorkspaceId().equals(QUARANTINE_ORG_ID)
                        && !inst.getWorkspaceId().equals(effectiveWsId))
                        || (inst.getOrganizationId() != null
                        && !inst.getOrganizationId().equals(QUARANTINE_ORG_ID)
                        && !inst.getOrganizationId().equals(organizationId));
                candidates.add(new InstallationCandidateDto(
                        inst.getInstallationId(),
                        inst.getAccountId(),
                        inst.getAccountLogin(),
                        inst.getAccountType(),
                        inst.getRepositorySelection(),
                        alreadyAssociated,
                        inst.getWorkspaceId(),
                        inst.getStatus()
                ));
            }
        } else if (!isPersonal && organizationId != null) {
            // Organization workspace candidate check
            installationRepository.findByOrganizationId(organizationId).ifPresent(inst -> {
                candidates.add(new InstallationCandidateDto(
                        inst.getInstallationId(),
                        inst.getAccountId(),
                        inst.getAccountLogin(),
                        inst.getAccountType(),
                        inst.getRepositorySelection(),
                        true,
                        inst.getWorkspaceId(),
                        inst.getStatus()
                ));
            });
        }

        // Regardless of personal or organization workspace, if candidates is empty, query GitHub App API directly
        if (candidates.isEmpty() && gitHubAppConfig.isConfigured()) {
            if (userGitHubLogin != null) {
                try {
                    Optional<GitHubInstallationDetails> ghDetails = gitHubAppClient.findUserInstallation(userGitHubLogin);
                    if (ghDetails.isPresent()) {
                        GitHubInstallationDetails d = ghDetails.get();
                        candidates.add(new InstallationCandidateDto(
                                d.id(),
                                d.accountId(),
                                d.accountLogin(),
                                d.accountType(),
                                d.repositorySelection(),
                                false,
                                null,
                                InstallationStatus.CLAIMABLE
                        ));
                    }
                } catch (Exception e) {
                    log.debug("GitHub App API discovery for user {} returned: {}", userGitHubLogin, e.getMessage());
                }
            }

            if (candidates.isEmpty()) {
                try {
                    List<GitHubInstallationDetails> appInstalls = gitHubAppClient.listAppInstallations();
                    GitHubInstallationDetails matched = null;
                    for (GitHubInstallationDetails d : appInstalls) {
                        boolean loginMatch = (userGitHubLogin != null && userGitHubLogin.equalsIgnoreCase(d.accountLogin()));
                        boolean idMatch = (userGitHubId != null && userGitHubId.equals(d.accountId()));
                        if (loginMatch || idMatch) {
                            matched = d;
                            break;
                        }
                    }
                    if (matched != null) {
                        candidates.add(new InstallationCandidateDto(
                                matched.id(),
                                matched.accountId(),
                                matched.accountLogin(),
                                matched.accountType(),
                                matched.repositorySelection(),
                                false,
                                null,
                                InstallationStatus.CLAIMABLE
                        ));
                    }
                } catch (Exception e) {
                    log.debug("GitHub App listAppInstallations returned: {}", e.getMessage());
                }
            }
        }

        String appInstallUrl = gitHubAppConfig.getAppInstallUrl();
        String message = currentInstallation != null
                ? "GitHub App installation is active and synchronized."
                : (!candidates.isEmpty()
                        ? "GitHub App installation discovered. Ready to onboard."
                        : "No GitHub App installation detected. Please install the ForgeAI GitHub App.");

        return new InstallationDiscoveryResponse(
                currentInstallation,
                candidates,
                userGitHubLogin,
                userGitHubId,
                gitHubConnected,
                appInstallUrl,
                message
        );
    }

    /**
     * Automatically onboards an installation without the user typing an installation ID.
     */
    @Transactional
    public GitHubInstallation autoOnboard(
            UUID callerUserId,
            UUID workspaceId,
            UUID organizationId,
            Long optionalInstallationId) {

        UUID effectiveWsId = resolveEffectiveWorkspaceId(organizationId, workspaceId);
        validateWorkspaceAccess(effectiveWsId, organizationId, callerUserId);
        gitHubAppConfig.requireConfigured();

        Long targetInstallationId = optionalInstallationId;

        if (targetInstallationId == null || targetInstallationId <= 0) {
            // Automatically discover from candidates
            InstallationDiscoveryResponse discovery = discoverInstallations(callerUserId, effectiveWsId, organizationId);
            if (!discovery.candidates().isEmpty()) {
                targetInstallationId = discovery.candidates().get(0).installationId();
            } else if (discovery.currentInstallation() != null) {
                targetInstallationId = discovery.currentInstallation().getInstallationId();
            } else {
                throw new IllegalStateException("No GitHub App installation found for this account. Please install the ForgeAI GitHub App first.");
            }
        }

        return validateAndAssociate(callerUserId, effectiveWsId, organizationId, targetInstallationId);
    }

    /**
     * Handles GitHub App setup URL redirect (?installation_id=...).
     * Validates installation ownership with cryptographic/API checks against GitHub.
     */
    @Transactional
    public GitHubInstallation handleSetupCallback(
            UUID callerUserId,
            UUID workspaceId,
            UUID organizationId,
            Long installationId) {

        if (installationId == null || installationId <= 0) {
            throw new IllegalArgumentException("Valid installationId is required in setup callback.");
        }

        UUID effectiveWsId = resolveEffectiveWorkspaceId(organizationId, workspaceId);
        validateWorkspaceAccess(effectiveWsId, organizationId, callerUserId);
        gitHubAppConfig.requireConfigured();

        log.info("[GitHub] Processing setup callback for installationId={}, workspaceId={}, userId={}",
                installationId, effectiveWsId, callerUserId);

        return validateAndAssociate(callerUserId, effectiveWsId, organizationId, installationId);
    }

    /**
     * Core validation and association routine. Enforces tenant boundaries and ownership.
     */
    public GitHubInstallation validateAndAssociate(
            UUID callerUserId,
            UUID effectiveWsId,
            UUID organizationId,
            Long installationId) {

        // 1. Authoritative metadata fetch from GitHub using App JWT
        GitHubInstallationDetails details = gitHubAppClient.getInstallationDetails(installationId);
        if (details == null) {
            if (metrics != null) {
                metrics.recordInstallationFailure();
            }
            throw new GitHubAccessDeniedException("Installation " + installationId + " could not be resolved on GitHub.");
        }

        UUID targetOrg = organizationId;
        UUID targetWs = effectiveWsId;
        if (targetOrg == null && targetWs != null && workspaceRepository != null) {
            var wsOpt = workspaceRepository.findById(targetWs);
            if (wsOpt.isPresent() && "ORGANIZATION".equalsIgnoreCase(wsOpt.get().getType()) && wsOpt.get().getOrganizationId() != null) {
                targetOrg = wsOpt.get().getOrganizationId();
            }
        }

        String scope;
        if (targetOrg != null) {
            scope = "ORGANIZATION";
            targetWs = targetOrg;
        } else {
            scope = "PERSONAL";
            targetOrg = null;
        }

        // 2. Strict Ownership Validation (Anti-Spoofing)
        if (callerUserId == null) {
            throw new GitHubAccessDeniedException(
                    "Authenticated user identity is required to associate a GitHub installation.");
        }
        if ("PERSONAL".equalsIgnoreCase(scope) || "User".equalsIgnoreCase(details.accountType())) {
            Optional<IdentityServiceClient.UserGitHubProfile> profileOpt = identityServiceClient.getUserGitHubProfile(callerUserId);
            if (profileOpt.isEmpty() || !profileOpt.get().connected()) {
                log.warn("[Security] Installation ownership verification failed closed: caller {} has no connected GitHub identity or identity-service unreachable", callerUserId);
                if (metrics != null) {
                    metrics.recordInstallationOwnershipRejection();
                    metrics.recordInstallationFailure();
                }
                throw new GitHubAccessDeniedException(
                        "Cannot verify ownership of GitHub installation " + installationId
                                + ". Please ensure your GitHub account is connected and try again.");
            }
            IdentityServiceClient.UserGitHubProfile profile = profileOpt.get();
            boolean idMatches = profile.githubUserId() != null && profile.githubUserId().equals(details.accountId());
            boolean loginMatches = profile.githubLogin() != null && profile.githubLogin().equalsIgnoreCase(details.accountLogin());

            if (!idMatches && !loginMatches) {
                log.warn("[Security] Installation ownership verification failed! Caller GitHub account '{}/{}' != Installation account '{}/{}'",
                        profile.githubLogin(), profile.githubUserId(), details.accountLogin(), details.accountId());
                if (metrics != null) {
                    metrics.recordInstallationOwnershipRejection();
                    metrics.recordInstallationFailure();
                }
                throw new GitHubAccessDeniedException(
                        "Installation " + installationId + " belongs to GitHub account '" + details.accountLogin() +
                                "', which does not match your authenticated GitHub account.");
            }
        }

        // 3. Multi-Tenant Collision Check & Cross-User Anti-Hijacking
        Optional<GitHubInstallation> existingClaimOpt = installationRepository.findByInstallationId(installationId);
        if (existingClaimOpt.isPresent()) {
            GitHubInstallation existing = existingClaimOpt.get();
            UUID QUARANTINE_ORG_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");
            boolean inQuarantine = QUARANTINE_ORG_ID.equals(existing.getOrganizationId())
                    || existing.getStatus() == InstallationStatus.QUARANTINED
                    || existing.getStatus() == InstallationStatus.DISCOVERED
                    || existing.getStatus() == InstallationStatus.CLAIMABLE;

            if (!inQuarantine) {
                // If installation is already claimed by another user, forbid reassignment
                if (existing.getClaimedByUserId() != null && callerUserId != null && !callerUserId.equals(existing.getClaimedByUserId())) {
                    log.warn("[Security] Cross-user installation hijack attempt blocked! Existing owner={}, Caller={}",
                            existing.getClaimedByUserId(), callerUserId);
                    if (metrics != null) {
                        metrics.recordInstallationOwnershipRejection();
                        metrics.recordInstallationFailure();
                    }
                    throw new GitHubAccessDeniedException(
                            "Installation " + installationId + " is already claimed by another user.");
                }

                // Verify no cross-organization or org->personal hijack for active installations
                if (existing.getOrganizationId() != null && !existing.getOrganizationId().equals(targetOrg)) {
                    log.warn("[Security] Cross-org installation hijack attempt blocked! Existing org={}, Target org={}",
                            existing.getOrganizationId(), targetOrg);
                    if (metrics != null) {
                        metrics.recordInstallationOwnershipRejection();
                        metrics.recordInstallationFailure();
                    }
                    throw new GitHubAccessDeniedException(
                            "Installation " + installationId + " is already claimed by another organization.");
                }

                // If claimed by same user OR unclaimed, allow workspace migration
                if (existing.getClaimedByUserId() == null || callerUserId.equals(existing.getClaimedByUserId())) {
                    log.info("[GitHub] Associating/migrating installation {} to workspace {}, org {}, scope {}",
                            installationId, targetWs, targetOrg, scope);
                    existing.setWorkspaceId(targetWs);
                    existing.setOrganizationId(targetOrg);
                    existing.setScope(scope);
                    existing.setStatus(InstallationStatus.ACTIVE);
                    if (callerUserId != null) {
                        existing.setClaimedByUserId(callerUserId);
                    }
                    existing.setUpdatedAt(Instant.now());
                    existing.setLastSyncedAt(Instant.now());
                    GitHubInstallation saved = installationRepository.save(existing);
                    if (metrics != null) metrics.recordInstallationSuccess();
                    if (metrics != null) metrics.recordRepositoryDiscoverySuccess();
                    return saved;
                }

                if (targetOrg != null && targetOrg.equals(existing.getOrganizationId())) {
                    if (metrics != null) metrics.recordInstallationSuccess();
                    return existing;
                }
                if (targetWs != null && targetWs.equals(existing.getWorkspaceId())) {
                    if (metrics != null) metrics.recordInstallationSuccess();
                    return existing;
                }

                if (metrics != null) {
                    metrics.recordInstallationOwnershipRejection();
                    metrics.recordInstallationFailure();
                }
                throw new GitHubAccessDeniedException(
                        "Installation " + installationId + " is already claimed by another organization or workspace.");
            }
        }

        // 4. Update or Create Installation Record
        GitHubInstallation installation;
        if (existingClaimOpt.isPresent()) {
            installation = existingClaimOpt.get();
            installation.setOrganizationId(targetOrg);
            installation.setWorkspaceId(targetWs);
            installation.setScope(scope);
            installation.setGithubAppId(details.appId());
            installation.setAccountId(details.accountId());
            installation.setAccountLogin(details.accountLogin());
            installation.setAccountType(details.accountType());
            installation.setRepositorySelection(details.repositorySelection());
            installation.setClaimedByUserId(callerUserId);
            installation.setStatus(InstallationStatus.ACTIVE);
            installation.setUpdatedAt(Instant.now());
            installation.setLastSyncedAt(Instant.now());
        } else {
            installation = GitHubInstallation.builder()
                    .organizationId(targetOrg)
                    .workspaceId(targetWs)
                    .scope(scope)
                    .installationId(installationId)
                    .githubAppId(details.appId())
                    .accountId(details.accountId())
                    .accountLogin(details.accountLogin())
                    .accountType(details.accountType())
                    .repositorySelection(details.repositorySelection())
                    .claimedByUserId(callerUserId)
                    .status(InstallationStatus.ACTIVE)
                    .createdAt(Instant.now())
                    .updatedAt(Instant.now())
                    .lastSyncedAt(Instant.now())
                    .build();
        }

        GitHubInstallation savedInstallation = installationRepository.save(installation);
        if (telemetryReconciler != null) {
            telemetryReconciler.reconcile();
        }
        if (metrics != null) {
            metrics.recordInstallationSuccess();
        }

        log.info("[GitHub] Successfully associated installation {} with workspace {} (scope={})",
                installationId, effectiveWsId, scope);

        // 5. Automatic Repository Discovery verification
        try {
            List<GitHubRepositoryMetadata> accessibleRepos = gitHubAppClient.listInstallationRepositories(installationId);
            if (metrics != null) {
                metrics.recordRepositoryDiscoverySuccess();
            }
            log.info("[GitHub] Discovered {} accessible repositories for installation {} ready for import",
                    accessibleRepos.size(), installationId);
        } catch (Exception e) {
            log.warn("[GitHub] Could not immediately discover repositories for installation {}: {}", installationId, e.getMessage());
            if (metrics != null) {
                metrics.recordRepositoryDiscoveryFailure();
            }
        }

        return savedInstallation;
    }

    private void syncRepositoryRecord(GitHubRepositoryMetadata ghRepo, GitHubInstallation installation) {
        UUID targetOrg = installation.getOrganizationId();
        UUID targetWs = installation.getWorkspaceId();
        String targetScope = (targetOrg != null) ? "ORGANIZATION" : "PERSONAL";
        if ("ORGANIZATION".equals(targetScope)) {
            targetWs = targetOrg;
        } else {
            targetOrg = null;
        }

        Optional<Repository> existing = repositoryRepository.findByGithubRepoId(ghRepo.id());
        Repository repo;
        if (existing.isPresent()) {
            repo = existing.get();
            repo.setName(ghRepo.name());
            repo.setFullName(ghRepo.fullName());
            repo.setDefaultBranch(ghRepo.defaultBranch());
            repo.setIsPrivate(ghRepo.isPrivate());
            repo.setInstallationId(installation.getInstallationId());
            repo.setWorkspaceId(targetWs);
            repo.setOrganizationId(targetOrg);
            repo.setScope(targetScope);
            repo.setSyncStatus(RepositorySyncStatus.SYNCED);
            repo.setLastSyncedAt(Instant.now());
            repo.setUpdatedAt(Instant.now());
            repositoryRepository.save(repo);
        } else {
            repo = Repository.builder()
                    .organizationId(targetOrg)
                    .workspaceId(targetWs)
                    .scope(targetScope)
                    .installationId(installation.getInstallationId())
                    .githubRepoId(ghRepo.id())
                    .name(ghRepo.name())
                    .fullName(ghRepo.fullName())
                    .defaultBranch(ghRepo.defaultBranch())
                    .isPrivate(ghRepo.isPrivate())
                    .syncStatus(RepositorySyncStatus.SYNCED)
                    .lastSyncedAt(Instant.now())
                    .createdAt(Instant.now())
                    .updatedAt(Instant.now())
                    .build();
            repo = repositoryRepository.save(repo);

            RepositoryConnectedEvent event = RepositoryConnectedEvent.builder()
                    .repositoryId(repo.getId())
                    .organizationId(repo.getOrganizationId())
                    .workspaceId(repo.getWorkspaceId())
                    .scope(repo.getScope() != null ? repo.getScope() : (repo.getOrganizationId() != null ? "ORGANIZATION" : "PERSONAL"))
                    .githubRepoId(repo.getGithubRepoId())
                    .fullName(repo.getFullName())
                    .defaultBranch(repo.getDefaultBranch())
                    .timestamp(Instant.now())
                    .build();
            outboxService.publish(event, UUID.randomUUID().toString(), "Repository", repo.getId().toString());
        }
    }

    private UUID resolveEffectiveWorkspaceId(UUID organizationId, UUID workspaceId) {
        if (workspaceId != null) {
            if (organizationId != null && !isPersonalWorkspace(workspaceId)) {
                return organizationId;
            }
            return workspaceId;
        }
        if (organizationId != null) return organizationId;
        throw new IllegalArgumentException("Either workspaceId or organizationId must be provided");
    }

    private boolean isPersonalWorkspace(UUID workspaceId) {
        if (workspaceId == null || workspaceRepository == null) return false;
        return workspaceRepository.findById(workspaceId)
                .map(ws -> "PERSONAL".equalsIgnoreCase(ws.getType()))
                .orElse(false);
    }

    private void validateWorkspaceAccess(UUID workspaceId, UUID organizationId, UUID callerUserId) {
        if (workspaceId == null || workspaceRepository == null) return;
        workspaceRepository.findById(workspaceId).ifPresent(ws -> {
            if ("PERSONAL".equalsIgnoreCase(ws.getType())) {
                if (callerUserId == null || !callerUserId.equals(ws.getOwnerUserId())) {
                    throw new GitHubAccessDeniedException("Access denied: You do not own this personal workspace");
                }
            }
        });
    }
}
