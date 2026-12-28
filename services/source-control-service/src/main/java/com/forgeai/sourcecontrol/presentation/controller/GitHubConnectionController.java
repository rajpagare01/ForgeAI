package com.forgeai.sourcecontrol.presentation.controller;

import com.forgeai.sourcecontrol.application.dto.GitHubConnectionResponse;
import com.forgeai.sourcecontrol.application.service.GitHubConnectionService;
import com.forgeai.sourcecontrol.application.service.GitHubInstallationDiscoveryService;
import com.forgeai.sourcecontrol.application.service.GitHubInstallationStateService;
import com.forgeai.sourcecontrol.domain.exception.DuplicateResourceException;
import com.forgeai.sourcecontrol.domain.model.GitHubInstallation;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAccessDeniedException;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppConfig;
import com.forgeai.sourcecontrol.infrastructure.persistence.entity.GitHubInstallationStateJpaEntity;
import com.forgeai.sourcecontrol.infrastructure.security.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Unified orchestration REST controller for single-click "Connect GitHub" flow.
 * Provides consolidated connection state, single-action connect/setup handling,
 * secure server-side state generation, dual callback processing, and live repository
 * discovery without exposing manual numeric installation IDs.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/github")
@RequiredArgsConstructor
public class GitHubConnectionController {

    private final GitHubConnectionService connectionService;
    private final GitHubInstallationDiscoveryService discoveryService;
    private final GitHubInstallationStateService stateService;
    private final GitHubAppConfig gitHubAppConfig;

    @Value("${forgeai.frontend.url:http://localhost:3000}")
    private String frontendUrl;

    public record ConnectRequest(UUID workspaceId, Long installationId) {}
    public record ReconcileRequest(UUID workspaceId) {}
    public record InstallationStartRequest(UUID workspaceId) {}
    public record InstallationStartResponse(String state, String installUrl) {}
    public record InstallationCallbackRequest(Long installationId, String state, UUID workspaceId) {}

    /**
     * Consolidates GitHub OAuth status, GitHub App installation status,
     * and repository metrics into a single unified payload.
     */
    @GetMapping("/connection")
    public ResponseEntity<GitHubConnectionResponse> getConnection(
            @RequestParam(required = false) UUID workspaceId,
            @RequestParam(required = false, defaultValue = "false") boolean lightweight) {

        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        UUID effectiveWsId = workspaceId != null ? workspaceId : TenantContext.getWorkspaceId();

        GitHubConnectionResponse response = connectionService.getConnectionStatus(userId, effectiveWsId, orgId, !lightweight);
        return ResponseEntity.ok(response);
    }

    /**
     * Generates a cryptographically secure, single-use server-side state token
     * bound to the caller's authenticated user and active workspace, then returns
     * the authoritative GitHub App install URL with state parameter appended.
     */
    @PostMapping("/installation-start")
    public ResponseEntity<InstallationStartResponse> startInstallation(
            @RequestBody(required = false) InstallationStartRequest request) {

        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        UUID effectiveWsId = (request != null && request.workspaceId() != null)
                ? request.workspaceId()
                : TenantContext.getWorkspaceId();

        if (userId == null) {
            throw new IllegalStateException("Authenticated user required to initiate GitHub App installation");
        }
        if (orgId != null) {
            effectiveWsId = orgId;
        } else if (effectiveWsId == null) {
            throw new IllegalStateException("Workspace context is required to start GitHub App installation.");
        }

        // If installation is already completed on GitHub, auto-claim and return directly
        // instead of getting stuck on GitHub's /settings/installations/{id} page!
        try {
            GitHubConnectionResponse connected = connectionService.connectGitHub(userId, effectiveWsId, orgId, null);
            if (connected != null && "ACTIVE".equalsIgnoreCase(connected.installationStatus()) && connected.installationId() != null) {
                String localRedirect = "/repositories?installed=true&installation_id=" + connected.installationId();
                log.info("[GitHub] Existing installation {} auto-onboarded for user={}, workspace={}",
                        connected.installationId(), userId, effectiveWsId);
                return ResponseEntity.ok(new InstallationStartResponse("auto-onboarded", localRedirect));
            }
        } catch (GitHubAccessDeniedException ex) {
            String msg = ex.getMessage() != null ? ex.getMessage() : "";
            if (msg.toLowerCase().contains("already claimed")) {
                log.warn("[GitHub] Blocked redirect to GitHub install page because installation is already claimed: {}", msg);
                throw new DuplicateResourceException(
                        "Your GitHub App installation is already connected to another workspace. Switch to that workspace to use it, or disconnect it there first.");
            }
            log.debug("[GitHub] No existing installation auto-onboarded during startInstallation ({}); proceeding to GitHub install URL", msg);
        } catch (Exception e) {
            log.debug("[GitHub] No existing installation auto-onboarded during startInstallation ({}); proceeding to GitHub install URL", e.getMessage());
        }

        String scope = (orgId == null) ? "PERSONAL" : "ORGANIZATION";
        String stateToken = stateService.createInstallationState(userId, effectiveWsId, orgId, scope);

        String baseInstallUrl = gitHubAppConfig.getAppInstallUrl();
        String installUrl = baseInstallUrl + (baseInstallUrl.contains("?") ? "&" : "?") + "state=" + stateToken;

        log.info("[GitHub] Initiated installation flow for user={}, workspace={}, state={}",
                userId, effectiveWsId, stateToken);

        return ResponseEntity.ok(new InstallationStartResponse(stateToken, installUrl));
    }

    /**
     * Dual Callback (Mode A - Direct Browser Redirect from GitHub):
     * Handles GitHub App setup URL redirect (?installation_id=...&state=...).
     * Validates and single-use consumes server-side state, strictly validates ownership against GitHub,
     * associates the installation with the initiating user's workspace, and performs HTTP 302 redirect
     * back to the ForgeAI frontend repositories page.
     */
    @GetMapping("/installation-callback")
    public ResponseEntity<Void> handleInstallationCallbackGet(
            @RequestParam(name = "installation_id", required = false) Long installationId,
            @RequestParam(name = "setup_action", required = false) String setupAction,
            @RequestParam(name = "state", required = false) String state) {

        log.info("[GitHub Callback GET] Received setup redirect: installation_id={}, setup_action={}, statePresent={}",
                installationId, setupAction, (state != null && !state.isBlank()));

        if (installationId == null) {
            log.warn("[GitHub Callback GET] Missing installation_id parameter in callback redirect");
            String target = frontendUrl + "/repositories?error=" + URLEncoder.encode("Missing required callback parameters from GitHub", StandardCharsets.UTF_8);
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(target)).build();
        }

        if (state == null || state.isBlank()) {
            log.info("[GitHub Callback GET] Setup redirect without state token; redirecting to repositories with installation_id={}", installationId);
            String target = frontendUrl + "/repositories?installation_id=" + installationId + (setupAction != null ? "&setup_action=" + URLEncoder.encode(setupAction, StandardCharsets.UTF_8) : "");
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(target)).build();
        }

        try {
            // Validate and atomically consume single-use state token
            GitHubInstallationStateJpaEntity stateEntity = stateService.validateAndConsumeState(state, null, null);

            // Authoritatively validate ownership with GitHub API and bind to initiating user and workspace
            GitHubInstallation claimed = discoveryService.validateAndAssociate(
                    stateEntity.getUserId(),
                    stateEntity.getWorkspaceId(),
                    stateEntity.getOrganizationId(),
                    installationId
            );

            log.info("[GitHub Callback GET] Successfully onboarded installation {} for user={}, workspace={}",
                    claimed.getInstallationId(), stateEntity.getUserId(), stateEntity.getWorkspaceId());

            String target = frontendUrl + "/repositories?installed=true&installation_id=" + installationId;
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(target)).build();

        } catch (Exception ex) {
            log.error("[GitHub Callback GET] Installation verification failed: {}", ex.getMessage());
            String errorMsg = URLEncoder.encode(ex.getMessage() != null ? ex.getMessage() : "Installation verification failed", StandardCharsets.UTF_8);
            String target = frontendUrl + "/repositories?error=" + errorMsg;
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(target)).build();
        }
    }

    /**
     * Dual Callback (Mode B - Frontend Post-Back Forwarding):
     * Accepts callback payload from frontend or API client, consumes single-use state,
     * validates ownership, associates the installation, and returns HTTP 200 with updated connection status.
     */
    @PostMapping("/installation-callback")
    public ResponseEntity<GitHubConnectionResponse> handleInstallationCallbackPost(
            @RequestBody InstallationCallbackRequest request) {

        if (request == null || request.installationId() == null || request.installationId() <= 0) {
            throw new IllegalArgumentException("A valid installationId is required.");
        }
        if (request.state() == null || request.state().isBlank()) {
            throw new IllegalArgumentException("A valid state token is required.");
        }

        UUID callerUserId = TenantContext.getUserId();
        UUID orgId = TenantContext.getOrganizationId();
        UUID targetWsId = (orgId != null) ? orgId : (request.workspaceId() != null ? request.workspaceId() : TenantContext.getWorkspaceId());

        // Validate and atomically consume state (enforcing caller and workspace matching if present)
        // For organization workspaces, pass null as expectedWorkspaceId to avoid rejecting frontend workspace sub-UUID
        // when state was bound to orgId, then verify organization context matches.
        GitHubInstallationStateJpaEntity stateEntity = stateService.validateAndConsumeState(
                request.state(), callerUserId, orgId != null ? null : targetWsId);

        if (orgId != null && stateEntity.getOrganizationId() != null && !orgId.equals(stateEntity.getOrganizationId())) {
            throw new GitHubAccessDeniedException("GitHub installation state token does not match the active organization context.");
        }

        UUID effectiveUserId = callerUserId != null ? callerUserId : stateEntity.getUserId();
        UUID effectiveWsId = stateEntity.getWorkspaceId() != null ? stateEntity.getWorkspaceId() : targetWsId;
        UUID stateOrgId = stateEntity.getOrganizationId() != null ? stateEntity.getOrganizationId() : orgId;

        discoveryService.validateAndAssociate(effectiveUserId, effectiveWsId, stateOrgId, request.installationId());

        GitHubConnectionResponse response = connectionService.getConnectionStatus(effectiveUserId, effectiveWsId, stateOrgId);
        return ResponseEntity.ok(response);
    }

    /**
     * Unified connect endpoint: automatically discovers and associates the user's
     * GitHub App installation, validates ownership, and triggers initial repository sync.
     */
    @PostMapping("/connect")
    public ResponseEntity<GitHubConnectionResponse> connect(
            @RequestBody(required = false) ConnectRequest request) {

        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        UUID effectiveWsId = (request != null && request.workspaceId() != null)
                ? request.workspaceId()
                : TenantContext.getWorkspaceId();
        Long installationIdHint = request != null ? request.installationId() : null;

        GitHubConnectionResponse response = connectionService.connectGitHub(userId, effectiveWsId, orgId, installationIdHint);
        return ResponseEntity.ok(response);
    }

    /**
     * Reconciles repository access and synchronizes latest metadata from GitHub.
     */
    @PostMapping("/reconcile")
    public ResponseEntity<GitHubConnectionResponse> reconcile(
            @RequestBody(required = false) ReconcileRequest request) {

        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        UUID effectiveWsId = (request != null && request.workspaceId() != null)
                ? request.workspaceId()
                : TenantContext.getWorkspaceId();

        GitHubConnectionResponse response = connectionService.reconcileGitHub(userId, effectiveWsId, orgId);
        return ResponseEntity.ok(response);
    }
}
