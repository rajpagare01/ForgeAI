package com.forgeai.project.application.service;

import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.exception.ResourceNotFoundException;
import com.forgeai.project.domain.model.CodeLink;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.repository.CodeLinkRepository;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.persistence.entity.DeploymentJpaEntity;
import com.forgeai.project.infrastructure.persistence.entity.IncidentJpaEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataDeploymentRepository;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataIncidentRepository;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ReleaseAndDoraService {

    private static final Set<String> VALID_ENVIRONMENTS = Set.of("DEV", "STAGING", "PRODUCTION");
    private static final Set<String> VALID_STATUSES = Set.of("PENDING", "IN_PROGRESS", "SUCCEEDED", "FAILED", "ROLLED_BACK");
    private static final Set<String> TERMINAL_STATUSES = Set.of("SUCCEEDED", "FAILED", "ROLLED_BACK");
    private static final Set<String> VALID_SEVERITIES = Set.of("CRITICAL", "HIGH", "MEDIUM", "LOW");

    private final TaskApplicationService taskApplicationService;
    private final SpringDataDeploymentRepository deploymentRepository;
    private final SpringDataIncidentRepository incidentRepository;
    private final TaskRepository taskRepository;
    private final CodeLinkRepository codeLinkRepository;
    private final SpringDataWorkspaceRepository workspaceRepository;

    @Autowired(required = false)
    private IdentityServiceClient identityServiceClient;

    @Autowired(required = false)
    private AuditService auditService;

    public record DeploymentView(
            UUID id,
            UUID workspaceId,
            UUID organizationId,
            UUID projectId,
            UUID repositoryId,
            String environment,
            String versionTag,
            String commitSha,
            String status,
            Instant startedAt,
            Instant finishedAt,
            UUID deployedBy,
            UUID traceabilitySnapshotId,
            Instant createdAt
    ) {}

    public record IncidentView(
            UUID id,
            UUID workspaceId,
            UUID organizationId,
            UUID projectId,
            UUID deploymentId,
            String severity,
            String title,
            Instant detectedAt,
            Instant resolvedAt,
            Instant createdAt
    ) {}

    public record DoraMetricsView(
            UUID projectId,
            int windowDays,
            int totalProductionDeployments,
            double deploymentFrequencyPerDay,
            double deploymentFrequencyPerWeek,
            String deploymentFrequencyBand,
            double medianLeadTimeHours,
            double averageLeadTimeHours,
            int leadTimeSamples,
            String leadTimeBand,
            int failedProductionDeployments,
            double changeFailureRatePct,
            String changeFailureRateBand,
            int resolvedIncidentsCount,
            int openIncidentsCount,
            double medianMttrMinutes,
            double averageMttrMinutes,
            String mttrBand,
            String performanceBand
    ) {}

    @Transactional
    public DeploymentView createDeployment(
            UUID organizationId,
            UUID projectId,
            UUID userId,
            UUID repositoryId,
            String environment,
            String versionTag,
            String commitSha,
            String status,
            Instant startedAt,
            Instant finishedAt,
            UUID traceabilitySnapshotId) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to create deployment");
        }
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);
        TaskApplicationService.verifyProjectWriteAccess(project, userId, workspaceRepository, identityServiceClient);

        String env = normalizeEnvironment(environment);
        String st = normalizeStatus(status != null ? status : "PENDING");
        if (versionTag == null || versionTag.isBlank()) {
            throw new IllegalArgumentException("versionTag is required");
        }

        Instant now = Instant.now();
        Instant effectiveStart = startedAt != null ? startedAt : now;
        Instant effectiveEnd = finishedAt != null ? finishedAt : (TERMINAL_STATUSES.contains(st) ? now : null);

        DeploymentJpaEntity entity = DeploymentJpaEntity.builder()
                .workspaceId(project.getWorkspaceId() != null ? project.getWorkspaceId() : project.getId())
                .organizationId(project.getOrganizationId())
                .projectId(project.getId())
                .repositoryId(repositoryId)
                .environment(env)
                .versionTag(versionTag.trim())
                .commitSha(commitSha != null && !commitSha.isBlank() ? commitSha.trim() : null)
                .status(st)
                .startedAt(effectiveStart)
                .finishedAt(effectiveEnd)
                .deployedBy(userId)
                .traceabilitySnapshotId(traceabilitySnapshotId)
                .createdAt(now)
                .build();

        DeploymentJpaEntity saved = deploymentRepository.save(entity);
        recordAudit(project, userId, "DEPLOYMENT_CREATED", "DEPLOYMENT", saved.getId().toString(), "CREATE",
                Map.of("environment", env, "versionTag", saved.getVersionTag(), "status", st));
        return toDeploymentView(saved);
    }

    @Transactional(readOnly = true)
    public List<DeploymentView> listDeployments(UUID organizationId, UUID projectId, UUID userId) {
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);
        return deploymentRepository.findByProjectIdOrderByStartedAtDesc(project.getId())
                .stream()
                .map(this::toDeploymentView)
                .toList();
    }

    @Transactional
    public DeploymentView updateDeploymentStatus(
            UUID organizationId,
            UUID deploymentId,
            UUID userId,
            String status,
            Instant finishedAt) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required");
        }
        DeploymentJpaEntity entity = deploymentRepository.findById(deploymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Deployment not found"));
        Project project = taskApplicationService.resolveProject(organizationId, entity.getProjectId(), userId);
        TaskApplicationService.verifyProjectWriteAccess(project, userId, workspaceRepository, identityServiceClient);

        String st = normalizeStatus(status);
        entity.setStatus(st);
        if (finishedAt != null) {
            entity.setFinishedAt(finishedAt);
        } else if (TERMINAL_STATUSES.contains(st) && entity.getFinishedAt() == null) {
            entity.setFinishedAt(Instant.now());
        }
        DeploymentJpaEntity saved = deploymentRepository.save(entity);
        recordAudit(project, userId, "DEPLOYMENT_STATUS_UPDATED", "DEPLOYMENT", saved.getId().toString(), "UPDATE",
                Map.of("status", st));
        return toDeploymentView(saved);
    }

    @Transactional
    public IncidentView createIncident(
            UUID organizationId,
            UUID projectId,
            UUID userId,
            UUID deploymentId,
            String severity,
            String title,
            Instant detectedAt) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required");
        }
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);
        TaskApplicationService.verifyProjectWriteAccess(project, userId, workspaceRepository, identityServiceClient);

        String sev = severity != null ? severity.trim().toUpperCase(Locale.ROOT) : "HIGH";
        if (!VALID_SEVERITIES.contains(sev)) {
            throw new IllegalArgumentException("Invalid severity: " + sev);
        }
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Incident title is required");
        }
        if (deploymentId != null) {
            DeploymentJpaEntity dep = deploymentRepository.findById(deploymentId)
                    .orElseThrow(() -> new ResourceNotFoundException("Deployment not found"));
            if (!project.getId().equals(dep.getProjectId())) {
                throw new IllegalArgumentException("Deployment does not belong to this project");
            }
        }

        Instant now = Instant.now();
        IncidentJpaEntity entity = IncidentJpaEntity.builder()
                .workspaceId(project.getWorkspaceId() != null ? project.getWorkspaceId() : project.getId())
                .organizationId(project.getOrganizationId())
                .projectId(project.getId())
                .deploymentId(deploymentId)
                .severity(sev)
                .title(title.trim())
                .detectedAt(detectedAt != null ? detectedAt : now)
                .createdAt(now)
                .build();

        IncidentJpaEntity saved = incidentRepository.save(entity);
        recordAudit(project, userId, "INCIDENT_CREATED", "INCIDENT", saved.getId().toString(), "CREATE",
                Map.of("severity", sev, "title", saved.getTitle()));
        return toIncidentView(saved);
    }

    @Transactional(readOnly = true)
    public List<IncidentView> listIncidents(UUID organizationId, UUID projectId, UUID userId) {
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);
        return incidentRepository.findByProjectIdOrderByDetectedAtDesc(project.getId())
                .stream()
                .map(this::toIncidentView)
                .toList();
    }

    @Transactional
    public IncidentView resolveIncident(UUID organizationId, UUID incidentId, UUID userId, Instant resolvedAt) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required");
        }
        IncidentJpaEntity entity = incidentRepository.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException("Incident not found"));
        Project project = taskApplicationService.resolveProject(organizationId, entity.getProjectId(), userId);
        TaskApplicationService.verifyProjectWriteAccess(project, userId, workspaceRepository, identityServiceClient);

        Instant resolveTime = resolvedAt != null ? resolvedAt : Instant.now();
        if (resolveTime.isBefore(entity.getDetectedAt())) {
            throw new IllegalArgumentException("resolvedAt cannot precede detectedAt");
        }
        entity.setResolvedAt(resolveTime);
        IncidentJpaEntity saved = incidentRepository.save(entity);
        recordAudit(project, userId, "INCIDENT_RESOLVED", "INCIDENT", saved.getId().toString(), "RESOLVE",
                Map.of("resolvedAt", resolveTime.toString()));
        return toIncidentView(saved);
    }

    @Transactional(readOnly = true)
    public DoraMetricsView computeDoraMetrics(UUID organizationId, UUID projectId, UUID userId, int days) {
        int windowDays = Math.max(1, Math.min(days, 365));
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);

        Instant now = Instant.now();
        Instant since = now.minus(windowDays, ChronoUnit.DAYS);

        List<DeploymentJpaEntity> deployments = deploymentRepository
                .findByProjectIdAndStartedAtGreaterThanEqualOrderByStartedAtAsc(project.getId(), since);
        List<IncidentJpaEntity> incidents = incidentRepository
                .findByProjectIdAndDetectedAtGreaterThanEqualOrderByDetectedAtAsc(project.getId(), since);

        List<DeploymentJpaEntity> prodDeployments = deployments.stream()
                .filter(d -> "PRODUCTION".equalsIgnoreCase(d.getEnvironment()))
                .filter(d -> TERMINAL_STATUSES.contains(d.getStatus()))
                .toList();

        int totalProd = prodDeployments.size();
        int succeededProd = (int) prodDeployments.stream()
                .filter(d -> "SUCCEEDED".equalsIgnoreCase(d.getStatus()))
                .count();

        double freqPerDay = roundTwoDecimals(totalProd / (double) windowDays);
        double freqPerWeek = roundTwoDecimals(freqPerDay * 7.0);
        String freqBand = classifyDeploymentFrequency(freqPerDay);

        // Incident deployment references
        Set<UUID> incidentDeploymentIds = new HashSet<>();
        for (IncidentJpaEntity inc : incidents) {
            if (inc.getDeploymentId() != null) {
                incidentDeploymentIds.add(inc.getDeploymentId());
            }
        }

        int failedProd = (int) prodDeployments.stream()
                .filter(d -> "FAILED".equalsIgnoreCase(d.getStatus())
                        || "ROLLED_BACK".equalsIgnoreCase(d.getStatus())
                        || incidentDeploymentIds.contains(d.getId()))
                .count();

        double cfrPct = totalProd > 0 ? roundTwoDecimals((failedProd * 100.0) / totalProd) : 0.0;
        String cfrBand = totalProd > 0 ? classifyChangeFailureRate(cfrPct) : "LOW";

        // Lead time for changes: link via commitSha -> CodeLink -> Task, else recent DONE tasks, else deployment duration
        List<Task> projectTasks = project.getOrganizationId() != null
                ? taskRepository.findAllByOrganizationIdAndProjectId(project.getOrganizationId(), project.getId())
                : taskRepository.findAllByProjectId(project.getId());
        Map<UUID, Task> taskById = new HashMap<>();
        for (Task t : projectTasks) {
            taskById.put(t.getId(), t);
        }

        List<CodeLink> codeLinks = taskById.isEmpty()
                ? Collections.emptyList()
                : (project.getOrganizationId() != null
                        ? codeLinkRepository.findAllByOrganizationIdAndTaskIdIn(project.getOrganizationId(), taskById.keySet())
                        : codeLinkRepository.findAllByTaskIdIn(taskById.keySet()));

        List<Double> leadTimeHours = new ArrayList<>();
        for (DeploymentJpaEntity dep : prodDeployments) {
            Instant deployTime = dep.getFinishedAt() != null ? dep.getFinishedAt() : dep.getStartedAt();
            if (deployTime == null) continue;

            boolean matchedFromTasks = false;
            if (dep.getCommitSha() != null && !dep.getCommitSha().isBlank()) {
                String sha = dep.getCommitSha().trim().toLowerCase(Locale.ROOT);
                for (CodeLink cl : codeLinks) {
                    if (cl.getExternalRef() != null && cl.getExternalRef().toLowerCase(Locale.ROOT).startsWith(sha)) {
                        Task linkedTask = taskById.get(cl.getTaskId());
                        if (linkedTask != null && linkedTask.getCreatedAt() != null && !deployTime.isBefore(linkedTask.getCreatedAt())) {
                            leadTimeHours.add(Duration.between(linkedTask.getCreatedAt(), deployTime).toMinutes() / 60.0);
                            matchedFromTasks = true;
                        }
                    }
                }
            }
            if (!matchedFromTasks) {
                Optional<Instant> earliestTaskCreation = projectTasks.stream()
                        .filter(t -> t.getStatus() == TaskStatus.DONE && t.getCreatedAt() != null)
                        .filter(t -> {
                            Instant doneAt = t.getUpdatedAt() != null ? t.getUpdatedAt() : deployTime;
                            return !doneAt.isAfter(deployTime) && !doneAt.isBefore(since);
                        })
                        .map(Task::getCreatedAt)
                        .min(Comparator.naturalOrder());
                if (earliestTaskCreation.isPresent() && !deployTime.isBefore(earliestTaskCreation.get())) {
                    leadTimeHours.add(Duration.between(earliestTaskCreation.get(), deployTime).toMinutes() / 60.0);
                } else if (dep.getStartedAt() != null && dep.getFinishedAt() != null && !dep.getFinishedAt().isBefore(dep.getStartedAt())) {
                    leadTimeHours.add(Duration.between(dep.getStartedAt(), dep.getFinishedAt()).toMinutes() / 60.0);
                }
            }
        }

        double medianLead = roundTwoDecimals(median(leadTimeHours));
        double avgLead = roundTwoDecimals(average(leadTimeHours));
        String leadBand = leadTimeHours.isEmpty() ? "LOW" : classifyLeadTime(medianLead);

        // MTTR across resolved incidents
        List<Double> mttrMinutes = new ArrayList<>();
        int openIncidents = 0;
        for (IncidentJpaEntity inc : incidents) {
            if (inc.getResolvedAt() != null && inc.getDetectedAt() != null && !inc.getResolvedAt().isBefore(inc.getDetectedAt())) {
                mttrMinutes.add(Duration.between(inc.getDetectedAt(), inc.getResolvedAt()).toSeconds() / 60.0);
            } else {
                openIncidents++;
            }
        }
        double medianMttr = roundTwoDecimals(median(mttrMinutes));
        double avgMttr = roundTwoDecimals(average(mttrMinutes));
        String mttrBand = mttrMinutes.isEmpty() ? (totalProd > 0 && openIncidents == 0 ? "ELITE" : "LOW") : classifyMttr(medianMttr);

        String overallBand = aggregateBand(
                totalProd > 0 ? freqBand : "LOW",
                totalProd > 0 ? leadBand : "LOW",
                cfrBand,
                mttrBand
        );

        return new DoraMetricsView(
                project.getId(),
                windowDays,
                totalProd,
                freqPerDay,
                freqPerWeek,
                freqBand,
                medianLead,
                avgLead,
                leadTimeHours.size(),
                leadBand,
                failedProd,
                cfrPct,
                cfrBand,
                mttrMinutes.size(),
                openIncidents,
                medianMttr,
                avgMttr,
                mttrBand,
                overallBand
        );
    }

    private String classifyDeploymentFrequency(double perDay) {
        if (perDay >= 1.0) return "ELITE";
        if (perDay >= (1.0 / 7.0)) return "HIGH";
        if (perDay >= (1.0 / 30.0)) return "MEDIUM";
        return "LOW";
    }

    private String classifyLeadTime(double hours) {
        if (hours <= 24.0) return "ELITE";
        if (hours <= 168.0) return "HIGH";
        if (hours <= 720.0) return "MEDIUM";
        return "LOW";
    }

    private String classifyChangeFailureRate(double pct) {
        if (pct <= 5.0) return "ELITE";
        if (pct <= 15.0) return "HIGH";
        if (pct <= 30.0) return "MEDIUM";
        return "LOW";
    }

    private String classifyMttr(double minutes) {
        if (minutes <= 60.0) return "ELITE";
        if (minutes <= 1440.0) return "HIGH";
        if (minutes <= 10080.0) return "MEDIUM";
        return "LOW";
    }

    private String aggregateBand(String b1, String b2, String b3, String b4) {
        int sum = bandScore(b1) + bandScore(b2) + bandScore(b3) + bandScore(b4);
        int avg = (int) Math.round(sum / 4.0);
        return switch (avg) {
            case 4 -> "ELITE";
            case 3 -> "HIGH";
            case 2 -> "MEDIUM";
            default -> "LOW";
        };
    }

    private int bandScore(String band) {
        return switch (band) {
            case "ELITE" -> 4;
            case "HIGH" -> 3;
            case "MEDIUM" -> 2;
            default -> 1;
        };
    }

    private double median(List<Double> values) {
        if (values == null || values.isEmpty()) return 0.0;
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int mid = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return sorted.get(mid);
        }
        return (sorted.get(mid - 1) + sorted.get(mid)) / 2.0;
    }

    private double average(List<Double> values) {
        if (values == null || values.isEmpty()) return 0.0;
        double sum = 0.0;
        for (double v : values) sum += v;
        return sum / values.size();
    }

    private double roundTwoDecimals(double val) {
        return Math.round(val * 100.0) / 100.0;
    }

    private String normalizeEnvironment(String env) {
        if (env == null || env.isBlank()) throw new IllegalArgumentException("environment is required");
        String up = env.trim().toUpperCase(Locale.ROOT);
        if (!VALID_ENVIRONMENTS.contains(up)) {
            throw new IllegalArgumentException("Invalid environment. Must be DEV, STAGING, or PRODUCTION.");
        }
        return up;
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) throw new IllegalArgumentException("status is required");
        String up = status.trim().toUpperCase(Locale.ROOT);
        if (!VALID_STATUSES.contains(up)) {
            throw new IllegalArgumentException("Invalid deployment status: " + up);
        }
        return up;
    }

    private void recordAudit(Project project, UUID userId, String eventType, String entityType, String entityId, String action, Map<String, Object> meta) {
        if (auditService == null) return;
        UUID tenantKey = project.getOrganizationId() != null ? project.getOrganizationId() : project.getWorkspaceId();
        if (tenantKey == null) tenantKey = project.getId();
        auditService.recordEvent(tenantKey, userId != null ? userId.toString() : null, eventType, entityType, entityId, action, "SUCCESS", meta);
    }

    private DeploymentView toDeploymentView(DeploymentJpaEntity e) {
        return new DeploymentView(
                e.getId(), e.getWorkspaceId(), e.getOrganizationId(), e.getProjectId(),
                e.getRepositoryId(), e.getEnvironment(), e.getVersionTag(), e.getCommitSha(),
                e.getStatus(), e.getStartedAt(), e.getFinishedAt(), e.getDeployedBy(),
                e.getTraceabilitySnapshotId(), e.getCreatedAt()
        );
    }

    private IncidentView toIncidentView(IncidentJpaEntity e) {
        return new IncidentView(
                e.getId(), e.getWorkspaceId(), e.getOrganizationId(), e.getProjectId(),
                e.getDeploymentId(), e.getSeverity(), e.getTitle(), e.getDetectedAt(),
                e.getResolvedAt(), e.getCreatedAt()
        );
    }
}
