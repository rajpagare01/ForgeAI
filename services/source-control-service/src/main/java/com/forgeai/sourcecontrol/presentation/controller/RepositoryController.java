package com.forgeai.sourcecontrol.presentation.controller;

import com.forgeai.sourcecontrol.application.dto.BatchConnectRepositoryResult;
import com.forgeai.sourcecontrol.application.service.RepositoryApplicationService;
import com.forgeai.sourcecontrol.domain.exception.DuplicateResourceException;
import com.forgeai.sourcecontrol.domain.exception.ResourceNotFoundException;
import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAccessDeniedException;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubApiException;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppNotConfiguredException;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubRateLimitException;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubRepositoryMetadata;
import com.forgeai.sourcecontrol.infrastructure.security.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST controller for repository management.
 *
 * <p>All repository connections require a real GitHub App installation. No caller-supplied
 * GitHub IDs or repository metadata are accepted — everything is fetched from GitHub.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/repositories")
public class RepositoryController {

    private final RepositoryApplicationService repositoryApplicationService;
    private final com.forgeai.sourcecontrol.infrastructure.github.GitHubAppClient gitHubAppClient;
    private final com.forgeai.sourcecontrol.infrastructure.messaging.WorkflowRunTestingServiceForwarder workflowRunForwarder;

    @org.springframework.beans.factory.annotation.Autowired
    public RepositoryController(RepositoryApplicationService repositoryApplicationService,
                                com.forgeai.sourcecontrol.infrastructure.github.GitHubAppClient gitHubAppClient,
                                com.forgeai.sourcecontrol.infrastructure.messaging.WorkflowRunTestingServiceForwarder workflowRunForwarder) {
        this.repositoryApplicationService = repositoryApplicationService;
        this.gitHubAppClient = gitHubAppClient;
        this.workflowRunForwarder = workflowRunForwarder;
    }

    public RepositoryController(RepositoryApplicationService repositoryApplicationService) {
        this(repositoryApplicationService, null, null);
    }

    private UUID resolveWorkspaceId(UUID workspaceId) {
        UUID contextWsId = TenantContext.getWorkspaceId();
        if (contextWsId != null) {
            if (workspaceId != null && !workspaceId.equals(contextWsId)) {
                throw new com.forgeai.sourcecontrol.infrastructure.github.GitHubAccessDeniedException(
                        "Access denied: Requested workspaceId does not match authenticated workspace context");
            }
            return contextWsId;
        }
        if (workspaceId != null && TenantContext.getOrganizationId() == null && TenantContext.getUserId() == null) {
            throw new com.forgeai.sourcecontrol.infrastructure.github.GitHubAccessDeniedException(
                    "Access denied: Authenticated workspace context is required");
        }
        return workspaceId;
    }

    @GetMapping
    public ResponseEntity<List<Repository>> listRepositories(
            @RequestParam(required = false) UUID workspaceId) {
        UUID organizationId = TenantContext.getOrganizationId();
        return ResponseEntity.ok(repositoryApplicationService.listRepositories(
                organizationId, resolveWorkspaceId(workspaceId), TenantContext.getUserId()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Repository> getRepository(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId) {
        UUID organizationId = TenantContext.getOrganizationId();
        return ResponseEntity.ok(repositoryApplicationService.getRepository(
                organizationId, resolveWorkspaceId(workspaceId), id, TenantContext.getUserId()));
    }

    @GetMapping("/{id}/sync-status")
    public ResponseEntity<com.forgeai.sourcecontrol.domain.model.RepositorySyncStatusDTO> getRepositorySyncStatus(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId) {
        UUID organizationId = TenantContext.getOrganizationId();
        return ResponseEntity.ok(repositoryApplicationService.getSyncStatus(
                organizationId, resolveWorkspaceId(workspaceId), id));
    }

    @PostMapping("/{id}/reconcile")
    public ResponseEntity<com.forgeai.sourcecontrol.domain.model.RepositorySyncStatusDTO> reconcileRepository(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId,
            @RequestParam(required = false) String branch) {
        UUID organizationId = TenantContext.getOrganizationId();
        return ResponseEntity.ok(repositoryApplicationService.reconcileRepository(
                organizationId, resolveWorkspaceId(workspaceId), id, branch));
    }

    @GetMapping("/{id}/pull-requests")
    public ResponseEntity<List<com.forgeai.sourcecontrol.domain.model.PullRequest>> listPullRequestsForRepo(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId) {
        UUID organizationId = TenantContext.getOrganizationId();
        return ResponseEntity.ok(repositoryApplicationService.listPullRequests(
                organizationId, resolveWorkspaceId(workspaceId), id, TenantContext.getUserId()));
    }

    @PostMapping("/{id}/sync/pull-requests")
    public ResponseEntity<List<com.forgeai.sourcecontrol.domain.model.PullRequest>> syncPullRequests(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId) {
        UUID organizationId = TenantContext.getOrganizationId();
        return ResponseEntity.ok(repositoryApplicationService.syncPullRequests(
                organizationId, resolveWorkspaceId(workspaceId), id));
    }

    @PostMapping("/{id}/workflow-runs/sync")
    public ResponseEntity<Map<String, Object>> syncWorkflowRuns(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId,
            @RequestParam(required = false) String branch) {
        UUID organizationId = TenantContext.getOrganizationId();
        UUID effectiveWsId = resolveWorkspaceId(workspaceId);
        Repository repo = repositoryApplicationService.getRepository(
                organizationId, effectiveWsId, id, TenantContext.getUserId());
        if (repo == null) {
            return ResponseEntity.notFound().build();
        }

        int syncedCount = 0;
        String effectiveBranch = (branch != null && !branch.isBlank()) ? branch : repo.getDefaultBranch();
        if (effectiveBranch == null || effectiveBranch.isBlank()) effectiveBranch = "main";

        List<com.forgeai.sourcecontrol.infrastructure.github.GitHubAppClient.GitHubWorkflowRunSummary> runs = List.of();
        if (gitHubAppClient != null && repo.getInstallationId() != null && repo.getInstallationId() > 0) {
            runs = gitHubAppClient.getWorkflowRuns(repo.getInstallationId(), repo.getFullName(), effectiveBranch, 15);
        }

        if (runs != null && !runs.isEmpty()) {
            for (var run : runs) {
                com.forgeai.sourcecontrol.domain.event.WorkflowRunReceivedEvent event =
                        com.forgeai.sourcecontrol.domain.event.WorkflowRunReceivedEvent.builder()
                                .repositoryId(repo.getId())
                                .organizationId(repo.getOrganizationId())
                                .workspaceId(repo.getWorkspaceId())
                                .scope(repo.getScope() != null ? repo.getScope() : (repo.getOrganizationId() != null ? "ORGANIZATION" : "PERSONAL"))
                                .workflowRunId(run.id())
                                .workflowName(run.name())
                                .runNumber(run.runNumber())
                                .status(run.status())
                                .conclusion(run.conclusion())
                                .headBranch(run.headBranch())
                                .headSha(run.headSha())
                                .triggerEvent(run.event())
                                .runStartedAt(run.runStartedAt())
                                .completedAt(run.completedAt())
                                .htmlUrl(run.htmlUrl())
                                .timestamp(java.time.Instant.now())
                                .build();
                if (workflowRunForwarder != null) {
                    workflowRunForwarder.forward(event);
                    syncedCount++;
                }
            }
        }

        String syncStatus = workflowRunForwarder == null ? "SKIPPED" : "COMPLETED";
        return ResponseEntity.ok(Map.of(
                "repositoryId", id,
                "syncedRunsCount", syncedCount,
                "status", syncStatus
        ));
    }

    @GetMapping("/{id}/commits")
    public ResponseEntity<List<com.forgeai.sourcecontrol.domain.model.Commit>> listCommits(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId,
            @RequestParam(required = false) String branch) {
        UUID organizationId = TenantContext.getOrganizationId();
        return ResponseEntity.ok(repositoryApplicationService.listCommits(
                organizationId, resolveWorkspaceId(workspaceId), id, branch));
    }

    @PostMapping("/{id}/sync/commits")
    public ResponseEntity<List<com.forgeai.sourcecontrol.domain.model.Commit>> syncCommits(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId,
            @RequestParam(required = false) String branch) {
        UUID organizationId = TenantContext.getOrganizationId();
        return ResponseEntity.ok(repositoryApplicationService.syncCommits(
                organizationId, resolveWorkspaceId(workspaceId), id, branch));
    }

    @GetMapping("/{id}/branches")
    public ResponseEntity<List<com.forgeai.sourcecontrol.infrastructure.github.GitHubBranchMetadata>> listBranches(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId) {
        UUID organizationId = TenantContext.getOrganizationId();
        return ResponseEntity.ok(repositoryApplicationService.listBranches(
                organizationId, resolveWorkspaceId(workspaceId), id));
    }

    public record ProposePullRequestRequest(
            String base_commit_sha,
            String baseBranch,
            String branch_name,
            String branchName,
            String pr_title,
            String title,
            String pr_body,
            String body,
            List<Map<String, String>> files,
            Map<String, String> fileContents
    ) {}

    @PostMapping("/{id}/pull-requests/propose")
    public ResponseEntity<Map<String, Object>> proposePullRequest(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId,
            @RequestBody(required = false) ProposePullRequestRequest request) {
        UUID organizationId = TenantContext.getOrganizationId();
        Repository repo = repositoryApplicationService.getRepository(
                organizationId, resolveWorkspaceId(workspaceId), id, TenantContext.getUserId());
        String branchName = "forgeai/docs-update";
        if (request != null) {
            if (request.branch_name() != null && !request.branch_name().isBlank()) {
                branchName = request.branch_name();
            } else if (request.branchName() != null && !request.branchName().isBlank()) {
                branchName = request.branchName();
            }
        }
        String baseBranch = (request != null && request.baseBranch() != null && !request.baseBranch().isBlank())
                ? request.baseBranch()
                : (repo.getDefaultBranch() != null ? repo.getDefaultBranch() : "main");
        String title = "ForgeAI Automated Pull Request";
        if (request != null) {
            if (request.pr_title() != null && !request.pr_title().isBlank()) {
                title = request.pr_title();
            } else if (request.title() != null && !request.title().isBlank()) {
                title = request.title();
            }
        }
        String body = "Automated Pull Request generated by ForgeAI.";
        if (request != null) {
            if (request.pr_body() != null && !request.pr_body().isBlank()) {
                body = request.pr_body();
            } else if (request.body() != null && !request.body().isBlank()) {
                body = request.body();
            }
        }

        java.util.Map<String, String> fileContents = new java.util.HashMap<>();
        if (request != null) {
            if (request.files() != null) {
                for (Map<String, String> f : request.files()) {
                    String path = f.get("path") != null ? f.get("path") : f.get("file_path");
                    String content = f.get("content");
                    if (path != null && content != null) {
                        fileContents.put(path, content);
                    }
                }
            }
            if (request.fileContents() != null) {
                fileContents.putAll(request.fileContents());
            }
        }

        if (gitHubAppClient != null) {
            var result = gitHubAppClient.createBranchAndPullRequest(
                    repo.getInstallationId(),
                    repo.getFullName(),
                    baseBranch,
                    branchName,
                    title,
                    body,
                    fileContents
            );
            java.util.Map<String, Object> respMap = new java.util.HashMap<>();
            respMap.put("pr_number", result.prNumber() != null ? result.prNumber() : 1);
            respMap.put("pr_url", result.prUrl());
            respMap.put("prUrl", result.prUrl());
            respMap.put("branch_name", result.branchName());
            respMap.put("branchName", result.branchName());
            respMap.put("base_branch", result.baseBranch());
            respMap.put("repository_full_name", repo.getFullName());
            respMap.put("created_via_api", result.createdViaApi());
            respMap.put("message", result.message());
            respMap.put("status", "PROPOSED");
            return ResponseEntity.status(HttpStatus.CREATED).body(respMap);
        }

        String compareUrl = "https://github.com/" + repo.getFullName() + "/compare/" + baseBranch + "..." + branchName + "?expand=1";
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "pr_number", 1,
                "pr_url", compareUrl,
                "prUrl", compareUrl,
                "branch_name", branchName,
                "branchName", branchName,
                "base_branch", baseBranch,
                "repository_full_name", repo.getFullName(),
                "created_via_api", false,
                "status", "PROPOSED"
        ));
    }

    /**
     * Lists all GitHub repositories available to this organization or workspace's GitHub App installation.
     * All data is fetched live from GitHub — nothing is cached or fabricated.
     */
    @GetMapping("/available")
    public ResponseEntity<List<GitHubRepositoryMetadata>> listAvailableRepositories(
            @RequestParam(required = false) UUID workspaceId) {
        UUID organizationId = TenantContext.getOrganizationId();
        return ResponseEntity.ok(repositoryApplicationService.listAvailableRepositories(
                organizationId, resolveWorkspaceId(workspaceId), TenantContext.getUserId()));
    }

    /**
     * Connects a GitHub repository to this ForgeAI organization or workspace.
     */
    public record ConnectRepositoryRequest(
            @com.fasterxml.jackson.annotation.JsonProperty("fullName") String fullName,
            @com.fasterxml.jackson.annotation.JsonProperty("workspaceId") UUID workspaceId) {
        public ConnectRepositoryRequest(String fullName) {
            this(fullName, null);
        }
    }

    @PostMapping("/connect")
    public ResponseEntity<Repository> connectRepository(@RequestBody ConnectRepositoryRequest request) {
        UUID organizationId = TenantContext.getOrganizationId();
        if (request == null || request.fullName() == null || request.fullName().isBlank()) {
            throw new IllegalArgumentException("fullName is required (format: owner/repo)");
        }
        UUID effectiveWsId = resolveEffectiveRequestWorkspaceId(organizationId, request.workspaceId());
        Repository repo = repositoryApplicationService.connectRepository(
                organizationId, effectiveWsId, request.fullName().trim(), TenantContext.getUserId());
        return ResponseEntity.ok(repo);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> disconnectRepository(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId) {
        UUID organizationId = TenantContext.getOrganizationId();
        repositoryApplicationService.disconnectRepository(
                organizationId, resolveWorkspaceId(workspaceId), id, TenantContext.getUserId());
        return ResponseEntity.noContent().build();
    }

    /**
     * Connects multiple GitHub repositories in a single batch operation.
     */
    public record BatchConnectRequest(List<String> repositoryNames, UUID workspaceId) {}

    @PostMapping("/batch-connect")
    public ResponseEntity<List<BatchConnectRepositoryResult>> batchConnectRepositories(@RequestBody BatchConnectRequest request) {
        UUID organizationId = TenantContext.getOrganizationId();
        if (request == null || request.repositoryNames() == null || request.repositoryNames().isEmpty()) {
            throw new IllegalArgumentException("repositoryNames list is required");
        }
        UUID effectiveWsId = resolveEffectiveRequestWorkspaceId(organizationId, request.workspaceId());
        UUID callerUserId = TenantContext.getUserId();
        List<BatchConnectRepositoryResult> results = new java.util.ArrayList<>();
        for (String fullName : request.repositoryNames()) {
            if (fullName == null || fullName.isBlank()) {
                continue;
            }
            String trimmedName = fullName.trim();
            try {
                Repository connected = repositoryApplicationService.connectRepository(
                        organizationId, effectiveWsId, trimmedName, callerUserId);
                results.add(BatchConnectRepositoryResult.fromConnected(connected));
            } catch (DuplicateResourceException ex) {
                log.warn("[GitHub] Batch connect conflict for {}: {}", trimmedName, ex.getMessage());
                results.add(BatchConnectRepositoryResult.rejected(trimmedName, HttpStatus.CONFLICT.value(), ex.getMessage()));
            } catch (GitHubAccessDeniedException ex) {
                log.warn("[GitHub] Batch connect access denied for {}: {}", trimmedName, ex.getMessage());
                results.add(BatchConnectRepositoryResult.rejected(trimmedName, HttpStatus.FORBIDDEN.value(), ex.getMessage()));
            } catch (ResourceNotFoundException ex) {
                log.warn("[GitHub] Batch connect resource not found for {}: {}", trimmedName, ex.getMessage());
                results.add(BatchConnectRepositoryResult.rejected(trimmedName, HttpStatus.NOT_FOUND.value(), ex.getMessage()));
            } catch (GitHubRateLimitException ex) {
                log.warn("[GitHub] Batch connect rate-limited for {}: {}", trimmedName, ex.getMessage());
                results.add(BatchConnectRepositoryResult.rejected(trimmedName, HttpStatus.TOO_MANY_REQUESTS.value(), ex.getMessage()));
            } catch (GitHubAppNotConfiguredException ex) {
                log.warn("[GitHub] Batch connect service unavailable for {}: {}", trimmedName, ex.getMessage());
                results.add(BatchConnectRepositoryResult.rejected(trimmedName, HttpStatus.SERVICE_UNAVAILABLE.value(), ex.getMessage()));
            } catch (IllegalArgumentException ex) {
                log.warn("[GitHub] Batch connect invalid repository {}: {}", trimmedName, ex.getMessage());
                results.add(BatchConnectRepositoryResult.rejected(trimmedName, HttpStatus.BAD_REQUEST.value(), ex.getMessage()));
            } catch (GitHubApiException ex) {
                log.warn("[GitHub] Batch connect GitHub API error for {}: {}", trimmedName, ex.getMessage());
                results.add(BatchConnectRepositoryResult.rejected(trimmedName, HttpStatus.BAD_GATEWAY.value(), ex.getMessage()));
            } catch (Exception ex) {
                log.warn("[GitHub] Batch connect unexpected failure for {}: {}", trimmedName, ex.getMessage());
                results.add(BatchConnectRepositoryResult.rejected(trimmedName, HttpStatus.INTERNAL_SERVER_ERROR.value(), ex.getMessage()));
            }
        }
        if (results.isEmpty()) {
            throw new IllegalArgumentException("At least one valid repository name is required");
        }
        return ResponseEntity.ok(results);
    }

    private UUID resolveEffectiveRequestWorkspaceId(UUID organizationId, UUID requestedWorkspaceId) {
        UUID effectiveWsId = resolveWorkspaceId(requestedWorkspaceId);
        if (organizationId == null && effectiveWsId == null && TenantContext.getUserId() != null) {
            try {
                var inst = repositoryApplicationService.getClaimedInstallation(null, null, TenantContext.getUserId());
                if (inst != null) {
                    effectiveWsId = inst.getWorkspaceId();
                }
            } catch (Exception ex) {
                log.debug("Optional lookup skipped: {}", ex.getMessage());
            }
        }
        return effectiveWsId;
    }

    @GetMapping("/{id}/contents/**")
    public ResponseEntity<String> getFileContent(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID workspaceId,
            @RequestParam(required = false) String ref,
            jakarta.servlet.http.HttpServletRequest request) {
        UUID organizationId = TenantContext.getOrganizationId();
        String fullPath = (String) request.getAttribute(
                org.springframework.web.servlet.HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE);
        String bestMatchingPattern = (String) request.getAttribute(
                org.springframework.web.servlet.HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        org.springframework.util.AntPathMatcher apm = new org.springframework.util.AntPathMatcher();
        String path = apm.extractPathWithinPattern(bestMatchingPattern, fullPath);
        return ResponseEntity.ok(repositoryApplicationService.getFileContent(
                organizationId, resolveWorkspaceId(workspaceId), id, path, ref));
    }
}

