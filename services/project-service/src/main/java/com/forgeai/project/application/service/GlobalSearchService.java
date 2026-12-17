package com.forgeai.project.application.service;

import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.Requirement;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.repository.ProjectRepository;
import com.forgeai.project.domain.repository.RequirementRepository;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.infrastructure.client.AiServiceClient;
import com.forgeai.project.infrastructure.client.SourceControlClient;
import com.forgeai.project.infrastructure.client.TestingServiceClient;
import com.forgeai.project.infrastructure.client.dto.RemoteRepositoryDto;
import com.forgeai.project.infrastructure.client.dto.RemoteTestRunDto;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import com.forgeai.project.infrastructure.security.TenantContext;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class GlobalSearchService {

    private static final Set<String> ALL_TYPES = Set.of(
            "projects", "tasks", "requirements", "repositories", "test_runs", "code"
    );

    private final ProjectRepository projectRepository;
    private final RequirementRepository requirementRepository;
    private final TaskRepository taskRepository;
    private final SpringDataWorkspaceRepository workspaceRepository;
    private final SourceControlClient sourceControlClient;
    private final TestingServiceClient testingServiceClient;
    private final AiServiceClient aiServiceClient;

    private final ExecutorService executor = Executors.newFixedThreadPool(8, r -> {
        Thread t = new Thread(r, "forgeai-global-search");
        t.setDaemon(true);
        return t;
    });

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public record SearchHit(
            String type,
            String id,
            String title,
            String subtitle,
            String keyOrRef,
            String href,
            double score,
            Map<String, Object> metadata
    ) {}

    public record GlobalSearchResponse(
            String query,
            int totalCount,
            List<SearchHit> results,
            Map<String, Integer> countsByType,
            List<String> degradedServices
    ) {}

    public GlobalSearchResponse search(
            UUID organizationId,
            UUID workspaceId,
            UUID userId,
            String rawQuery,
            String rawTypes,
            int limit) {
        if (organizationId == null && workspaceId == null) {
            throw new AccessDeniedException("Tenant context is required for global search");
        }
        if (organizationId == null && userId == null) {
            throw new AccessDeniedException("Authenticated user context is required for personal workspace search");
        }
        if (organizationId == null) {
            workspaceRepository.findById(workspaceId).ifPresent(ws -> {
                if (ws.getOwnerUserId() != null && !userId.equals(ws.getOwnerUserId())) {
                    throw new AccessDeniedException("Access denied to workspace search outside ownership");
                }
            });
        }

        String query = rawQuery != null ? rawQuery.trim() : "";
        if (query.isEmpty()) {
            return new GlobalSearchResponse("", 0, Collections.emptyList(), Collections.emptyMap(), Collections.emptyList());
        }

        Set<String> enabledTypes = parseTypes(rawTypes);
        int cappedLimit = Math.max(1, Math.min(limit, 50));
        String needle = query.toLowerCase(Locale.ROOT);
        List<String> degraded = new CopyOnWriteArrayList<>();

        CompletableFuture<List<SearchHit>> localFuture = CompletableFuture.<List<SearchHit>>supplyAsync(() -> {
            if (!enabledTypes.contains("projects") && !enabledTypes.contains("tasks") && !enabledTypes.contains("requirements")) {
                return Collections.emptyList();
            }
            return searchLocalProjectDomain(organizationId, workspaceId, needle, enabledTypes);
        }, executor).orTimeout(3, TimeUnit.SECONDS).exceptionally(ex -> {
            log.warn("Local project search degraded: {}", ex.getMessage());
            degraded.add("project-service");
            return Collections.emptyList();
        });

        CompletableFuture<List<SearchHit>> repoFuture = CompletableFuture.<List<SearchHit>>supplyAsync(() -> {
            if (!enabledTypes.contains("repositories")) {
                return Collections.emptyList();
            }
            return withTenantContext(organizationId, workspaceId, userId, () -> {
                List<RemoteRepositoryDto> repos = sourceControlClient.listRepositories(workspaceId, organizationId);
                if (sourceControlClient.isUnavailable()) {
                    degraded.add("source-control-service");
                }
                List<SearchHit> hits = new ArrayList<>();
                for (RemoteRepositoryDto repo : repos) {
                    double score = scoreFields(needle, repo.getFullName(), repo.getName(), repo.getDefaultBranch());
                    if (score > 0.0) {
                        hits.add(new SearchHit(
                                "repository",
                                repo.getId() != null ? repo.getId().toString() : "",
                                repo.getFullName() != null ? repo.getFullName() : repo.getName(),
                                "Repository · default branch: " + (repo.getDefaultBranch() != null ? repo.getDefaultBranch() : "main"),
                                repo.getFullName(),
                                "/repositories",
                                score,
                                Map.of("syncStatus", repo.getSyncStatus() != null ? repo.getSyncStatus() : "UNKNOWN")
                        ));
                    }
                }
                return hits;
            });
        }, executor).orTimeout(3, TimeUnit.SECONDS).exceptionally(ex -> {
            log.warn("Source-control global search degraded/timed out: {}", ex.getMessage());
            degraded.add("source-control-service");
            return Collections.emptyList();
        });

        CompletableFuture<List<SearchHit>> testingFuture = CompletableFuture.<List<SearchHit>>supplyAsync(() -> {
            if (!enabledTypes.contains("test_runs")) {
                return Collections.emptyList();
            }
            return withTenantContext(organizationId, workspaceId, userId, () -> {
                List<RemoteTestRunDto> runs = testingServiceClient.listTestRuns(workspaceId, organizationId, null, null);
                if (testingServiceClient.isUnavailable()) {
                    degraded.add("testing-service");
                }
                List<SearchHit> hits = new ArrayList<>();
                for (RemoteTestRunDto run : runs) {
                    String shortSha = run.getCommitSha() != null && run.getCommitSha().length() > 7
                            ? run.getCommitSha().substring(0, 7)
                            : run.getCommitSha();
                    double score = scoreFields(needle, run.getWorkflowName(), run.getCommitSha(), run.getBranch(), run.getStatus(), run.getConclusion(), run.getEnvironment());
                    if (score > 0.0) {
                        String label = run.getWorkflowName() != null && !run.getWorkflowName().isBlank()
                                ? run.getWorkflowName() + (run.getRunNumber() != null ? " #" + run.getRunNumber() : "")
                                : "Test Run " + (shortSha != null ? shortSha : "");
                        hits.add(new SearchHit(
                                "test_run",
                                run.getId() != null ? run.getId().toString() : "",
                                label.trim(),
                                "Branch: " + Objects.toString(run.getBranch(), "main") + " · Status: " + Objects.toString(run.getStatus(), "UNKNOWN"),
                                shortSha,
                                "/test-runs",
                                score,
                                Map.of(
                                        "passed", run.getPassedTests() != null ? run.getPassedTests() : 0,
                                        "failed", run.getFailedTests() != null ? run.getFailedTests() : 0
                                )
                        ));
                    }
                }
                return hits;
            });
        }, executor).orTimeout(3, TimeUnit.SECONDS).exceptionally(ex -> {
            log.warn("Testing global search degraded/timed out: {}", ex.getMessage());
            degraded.add("testing-service");
            return Collections.emptyList();
        });

        CompletableFuture<List<SearchHit>> codeFuture = CompletableFuture.<List<SearchHit>>supplyAsync(() -> {
            if (!enabledTypes.contains("code") || organizationId == null) {
                return Collections.emptyList();
            }
            return withTenantContext(organizationId, workspaceId, userId, () -> {
                List<Map<String, Object>> codeMatches = aiServiceClient.semanticSearch(workspaceId, organizationId, query, Math.min(cappedLimit, 10));
                if (aiServiceClient.isUnavailable()) {
                    degraded.add("ai-service");
                }
                List<SearchHit> hits = new ArrayList<>();
                for (Map<String, Object> item : codeMatches) {
                    String filePath = Objects.toString(item.getOrDefault("file_path", item.getOrDefault("filePath", "code-chunk")), "code-chunk");
                    String symbol = Objects.toString(item.getOrDefault("symbol_name", item.getOrDefault("symbolName", "")), "");
                    String chunkId = Objects.toString(item.getOrDefault("id", filePath + ":" + symbol), filePath);
                    double sim = 0.72;
                    Object rawScore = item.getOrDefault("similarity", item.get("score"));
                    if (rawScore instanceof Number num) {
                        sim = Math.max(0.1, Math.min(1.0, num.doubleValue()));
                    }
                    hits.add(new SearchHit(
                            "code",
                            chunkId,
                            symbol.isBlank() ? filePath : symbol,
                            "Semantic Code Match · " + filePath,
                            filePath,
                            "/ai-insights",
                            sim,
                            Map.of("filePath", filePath)
                    ));
                }
                return hits;
            });
        }, executor).orTimeout(3, TimeUnit.SECONDS).exceptionally(ex -> {
            log.warn("AI code search degraded/timed out: {}", ex.getMessage());
            degraded.add("ai-service");
            return Collections.emptyList();
        });

        CompletableFuture.allOf(localFuture, repoFuture, testingFuture, codeFuture).join();

        List<SearchHit> merged = new ArrayList<>();
        merged.addAll(localFuture.getNow(Collections.emptyList()));
        merged.addAll(repoFuture.getNow(Collections.emptyList()));
        merged.addAll(testingFuture.getNow(Collections.emptyList()));
        merged.addAll(codeFuture.getNow(Collections.emptyList()));

        merged.sort(Comparator.comparingDouble(SearchHit::score).reversed()
                .thenComparing(SearchHit::title, String.CASE_INSENSITIVE_ORDER));

        Map<String, Integer> countsByType = new LinkedHashMap<>();
        for (SearchHit hit : merged) {
            countsByType.merge(hit.type(), 1, Integer::sum);
        }

        List<SearchHit> limited = merged.size() > cappedLimit ? merged.subList(0, cappedLimit) : merged;
        List<String> distinctDegraded = degraded.stream().distinct().sorted().toList();

        return new GlobalSearchResponse(query, merged.size(), limited, countsByType, distinctDegraded);
    }

    private List<SearchHit> searchLocalProjectDomain(
            UUID organizationId,
            UUID workspaceId,
            String needle,
            Set<String> enabledTypes) {
        List<Project> projects = (organizationId != null
                ? projectRepository.findAllByOrganizationId(organizationId)
                : projectRepository.findAllByWorkspaceId(workspaceId))
                .stream()
                .filter(p -> p.getDeletedAt() == null)
                .toList();

        List<SearchHit> hits = new ArrayList<>();
        if (enabledTypes.contains("projects")) {
            for (Project p : projects) {
                double score = scoreFields(needle, p.getKey(), p.getName(), p.getDescription());
                if (score > 0.0) {
                    hits.add(new SearchHit(
                            "project",
                            p.getId().toString(),
                            p.getName(),
                            "Project · " + p.getKey() + " · " + (p.getStatus() != null ? p.getStatus().name() : "ACTIVE"),
                            p.getKey(),
                            "/projects/" + p.getId(),
                            score,
                            Map.of("projectId", p.getId().toString(), "status", p.getStatus() != null ? p.getStatus().name() : "ACTIVE")
                    ));
                }
            }
        }

        List<UUID> projectIds = projects.stream().map(Project::getId).toList();
        if (projectIds.isEmpty()) {
            return hits;
        }

        if (enabledTypes.contains("requirements")) {
            List<Requirement> requirements = organizationId != null
                    ? requirementRepository.findAllByOrganizationIdAndProjectIdIn(organizationId, projectIds)
                    : requirementRepository.findAllByProjectIdIn(projectIds);
            for (Requirement req : requirements) {
                if (req.getDeletedAt() != null) continue;
                double score = scoreFields(needle, req.getIdentifier(), req.getTitle(), req.getDescription());
                if (score > 0.0) {
                    hits.add(new SearchHit(
                            "requirement",
                            req.getId().toString(),
                            req.getTitle(),
                            "Requirement · " + req.getIdentifier(),
                            req.getIdentifier(),
                            "/projects/" + req.getProjectId(),
                            score,
                            Map.of("projectId", req.getProjectId().toString())
                    ));
                }
            }
        }

        if (enabledTypes.contains("tasks")) {
            List<Task> tasks = organizationId != null
                    ? taskRepository.findAllByOrganizationIdAndProjectIdIn(organizationId, projectIds)
                    : taskRepository.findAllByProjectIdIn(projectIds);
            for (Task task : tasks) {
                if (task.getDeletedAt() != null) continue;
                double score = scoreFields(needle, task.getTaskKey(), task.getTitle(), task.getDescription());
                if (score > 0.0) {
                    hits.add(new SearchHit(
                            "task",
                            task.getId().toString(),
                            task.getTitle(),
                            "Task · " + task.getTaskKey() + " · " + (task.getStatus() != null ? task.getStatus().name() : "TODO"),
                            task.getTaskKey(),
                            "/projects/" + task.getProjectId(),
                            score,
                            Map.of(
                                    "projectId", task.getProjectId().toString(),
                                    "status", task.getStatus() != null ? task.getStatus().name() : "TODO",
                                    "priority", task.getPriority() != null ? task.getPriority().name() : "MEDIUM"
                            )
                    ));
                }
            }
        }
        return hits;
    }

    private Set<String> parseTypes(String rawTypes) {
        if (rawTypes == null || rawTypes.isBlank()) {
            return ALL_TYPES;
        }
        Set<String> parsed = Arrays.stream(rawTypes.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(ALL_TYPES::contains)
                .collect(Collectors.toSet());
        return parsed.isEmpty() ? ALL_TYPES : parsed;
    }

    private double scoreFields(String needle, String primaryKey, String title, String... secondary) {
        if (primaryKey != null) {
            String low = primaryKey.toLowerCase(Locale.ROOT);
            if (low.equals(needle)) return 1.0;
            if (low.startsWith(needle)) return 0.92;
            if (low.contains(needle)) return 0.85;
        }
        if (title != null) {
            String low = title.toLowerCase(Locale.ROOT);
            if (low.equals(needle)) return 0.95;
            if (low.startsWith(needle)) return 0.82;
            if (low.contains(needle)) return 0.72;
        }
        if (secondary != null) {
            for (String s : secondary) {
                if (s != null && s.toLowerCase(Locale.ROOT).contains(needle)) {
                    return 0.48;
                }
            }
        }
        return 0.0;
    }

    private <T> T withTenantContext(UUID organizationId, UUID workspaceId, UUID userId, Callable<T> fn) {
        try {
            TenantContext.set(organizationId, userId, Collections.emptyList());
            if (workspaceId != null) {
                TenantContext.setWorkspaceId(workspaceId);
            }
            return fn.call();
        } catch (RuntimeException re) {
            throw re;
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            TenantContext.clear();
        }
    }
}
