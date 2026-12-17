package com.forgeai.project.application.service;

import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.client.SourceControlClient;
import com.forgeai.project.infrastructure.client.TestingServiceClient;
import com.forgeai.project.infrastructure.persistence.entity.AuditEventEntity;
import com.forgeai.project.infrastructure.security.TenantContext;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditExplorerService {

    private static final int FETCH_LIMIT_PER_SERVICE = 200;

    private final AuditService localAuditService;
    private final IdentityServiceClient identityServiceClient;
    private final SourceControlClient sourceControlClient;
    private final TestingServiceClient testingServiceClient;

    private final ExecutorService executor = Executors.newFixedThreadPool(6, r -> {
        Thread t = new Thread(r, "forgeai-audit-explorer");
        t.setDaemon(true);
        return t;
    });

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public record UnifiedAuditEvent(
            String id,
            String service,
            String workspaceId,
            String organizationId,
            String actorUserId,
            String eventType,
            String entityType,
            String entityId,
            String action,
            String outcome,
            String correlationId,
            String traceId,
            Object metadata,
            Instant createdAt
    ) {}

    public record AuditExplorerPage(
            List<UnifiedAuditEvent> items,
            int totalItems,
            int page,
            int size,
            int totalPages,
            List<String> degradedServices
    ) {}

    public AuditExplorerPage queryAuditTrail(
            UUID organizationId,
            UUID workspaceId,
            UUID userId,
            String rolesHeader,
            String permissionsHeader,
            String serviceFilter,
            String actorIdFilter,
            String eventTypeFilter,
            Instant from,
            Instant to,
            String textQuery,
            int page,
            int size,
            boolean fetchAllForExport) {
        Set<String> targetServices = parseServices(serviceFilter);
        List<String> degraded = new CopyOnWriteArrayList<>();

        CompletableFuture<List<UnifiedAuditEvent>> projectFuture = CompletableFuture.<List<UnifiedAuditEvent>>supplyAsync(() -> {
            if (!targetServices.contains("project-service")) {
                return Collections.emptyList();
            }
            List<AuditEventEntity> events = organizationId != null
                    ? localAuditService.getRecentEventsForTenant(organizationId, FETCH_LIMIT_PER_SERVICE)
                    : localAuditService.getRecentEventsForWorkspace(workspaceId, FETCH_LIMIT_PER_SERVICE);
            return events.stream().map(this::fromLocalEntity).toList();
        }, executor).orTimeout(3, TimeUnit.SECONDS).exceptionally(ex -> {
            degraded.add("project-service");
            return Collections.emptyList();
        });

        CompletableFuture<List<UnifiedAuditEvent>> identityFuture = CompletableFuture.<List<UnifiedAuditEvent>>supplyAsync(() -> {
            if (!targetServices.contains("identity-service")) {
                return Collections.emptyList();
            }
            return withTenantContext(organizationId, workspaceId, userId, () -> {
                List<Map<String, Object>> rows = identityServiceClient.listAuditEvents(workspaceId, organizationId, FETCH_LIMIT_PER_SERVICE);
                if (identityServiceClient.isUnavailable()) {
                    degraded.add("identity-service");
                }
                return rows.stream().map(row -> fromRemoteMap("identity-service", row)).toList();
            });
        }, executor).orTimeout(3, TimeUnit.SECONDS).exceptionally(ex -> {
            degraded.add("identity-service");
            return Collections.emptyList();
        });

        CompletableFuture<List<UnifiedAuditEvent>> scmFuture = CompletableFuture.<List<UnifiedAuditEvent>>supplyAsync(() -> {
            if (!targetServices.contains("source-control-service")) {
                return Collections.emptyList();
            }
            return withTenantContext(organizationId, workspaceId, userId, () -> {
                List<Map<String, Object>> rows = sourceControlClient.listAuditEvents(
                        workspaceId, organizationId, rolesHeader, permissionsHeader, FETCH_LIMIT_PER_SERVICE);
                if (sourceControlClient.isUnavailable()) {
                    degraded.add("source-control-service");
                }
                return rows.stream().map(row -> fromRemoteMap("source-control-service", row)).toList();
            });
        }, executor).orTimeout(3, TimeUnit.SECONDS).exceptionally(ex -> {
            degraded.add("source-control-service");
            return Collections.emptyList();
        });

        CompletableFuture<List<UnifiedAuditEvent>> testingFuture = CompletableFuture.<List<UnifiedAuditEvent>>supplyAsync(() -> {
            if (!targetServices.contains("testing-service")) {
                return Collections.emptyList();
            }
            return withTenantContext(organizationId, workspaceId, userId, () -> {
                List<Map<String, Object>> rows = testingServiceClient.listAuditEvents(workspaceId, organizationId, FETCH_LIMIT_PER_SERVICE);
                if (testingServiceClient.isUnavailable()) {
                    degraded.add("testing-service");
                }
                return rows.stream().map(row -> fromRemoteMap("testing-service", row)).toList();
            });
        }, executor).orTimeout(3, TimeUnit.SECONDS).exceptionally(ex -> {
            degraded.add("testing-service");
            return Collections.emptyList();
        });

        CompletableFuture.allOf(projectFuture, identityFuture, scmFuture, testingFuture).join();

        List<UnifiedAuditEvent> combined = new ArrayList<>();
        combined.addAll(projectFuture.getNow(Collections.emptyList()));
        combined.addAll(identityFuture.getNow(Collections.emptyList()));
        combined.addAll(scmFuture.getNow(Collections.emptyList()));
        combined.addAll(testingFuture.getNow(Collections.emptyList()));

        String actorNeedle = actorIdFilter != null ? actorIdFilter.trim().toLowerCase(Locale.ROOT) : "";
        String eventNeedle = eventTypeFilter != null ? eventTypeFilter.trim().toLowerCase(Locale.ROOT) : "";
        String queryNeedle = textQuery != null ? textQuery.trim().toLowerCase(Locale.ROOT) : "";

        List<UnifiedAuditEvent> filtered = combined.stream()
                .filter(e -> actorNeedle.isEmpty()
                        || (e.actorUserId() != null && e.actorUserId().toLowerCase(Locale.ROOT).contains(actorNeedle)))
                .filter(e -> eventNeedle.isEmpty()
                        || (e.eventType() != null && e.eventType().toLowerCase(Locale.ROOT).contains(eventNeedle)))
                .filter(e -> from == null || (e.createdAt() != null && !e.createdAt().isBefore(from)))
                .filter(e -> to == null || (e.createdAt() != null && !e.createdAt().isAfter(to)))
                .filter(e -> queryNeedle.isEmpty() || matchesQuery(e, queryNeedle))
                .sorted(Comparator.comparing(UnifiedAuditEvent::createdAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        int totalItems = filtered.size();
        int safeSize = Math.max(1, Math.min(size, 200));
        int safePage = Math.max(0, page);
        List<UnifiedAuditEvent> items;
        if (fetchAllForExport) {
            items = filtered;
        } else {
            int start = Math.min(safePage * safeSize, totalItems);
            int end = Math.min(start + safeSize, totalItems);
            items = filtered.subList(start, end);
        }
        int totalPages = Math.max(1, (int) Math.ceil(totalItems / (double) safeSize));

        return new AuditExplorerPage(
                items,
                totalItems,
                safePage,
                safeSize,
                totalPages,
                degraded.stream().distinct().sorted().toList()
        );
    }

    public String toCsv(List<UnifiedAuditEvent> events) {
        StringBuilder sb = new StringBuilder();
        sb.append("id,createdAt,service,eventType,entityType,entityId,action,outcome,actorUserId,correlationId,traceId\n");
        for (UnifiedAuditEvent e : events) {
            sb.append(TaskExportService.csvCell(e.id())).append(',')
                    .append(TaskExportService.csvCell(e.createdAt() != null ? e.createdAt().toString() : "")).append(',')
                    .append(TaskExportService.csvCell(e.service())).append(',')
                    .append(TaskExportService.csvCell(e.eventType())).append(',')
                    .append(TaskExportService.csvCell(e.entityType())).append(',')
                    .append(TaskExportService.csvCell(e.entityId())).append(',')
                    .append(TaskExportService.csvCell(e.action())).append(',')
                    .append(TaskExportService.csvCell(e.outcome())).append(',')
                    .append(TaskExportService.csvCell(e.actorUserId())).append(',')
                    .append(TaskExportService.csvCell(e.correlationId())).append(',')
                    .append(TaskExportService.csvCell(e.traceId())).append('\n');
        }
        return sb.toString();
    }

    private Set<String> parseServices(String serviceFilter) {
        Set<String> all = Set.of("project-service", "identity-service", "source-control-service", "testing-service");
        if (serviceFilter == null || serviceFilter.isBlank()) {
            return all;
        }
        Set<String> matched = new HashSet<>();
        for (String raw : serviceFilter.split(",")) {
            String token = raw.trim().toLowerCase(Locale.ROOT);
            if (token.contains("project")) matched.add("project-service");
            else if (token.contains("identity") || token.contains("iam")) matched.add("identity-service");
            else if (token.contains("source") || token.contains("scm") || token.contains("git")) matched.add("source-control-service");
            else if (token.contains("test")) matched.add("testing-service");
        }
        return matched.isEmpty() ? all : matched;
    }

    private boolean matchesQuery(UnifiedAuditEvent e, String q) {
        return contains(e.service(), q)
                || contains(e.eventType(), q)
                || contains(e.entityType(), q)
                || contains(e.entityId(), q)
                || contains(e.action(), q)
                || contains(e.outcome(), q)
                || contains(e.actorUserId(), q)
                || contains(e.traceId(), q)
                || contains(e.correlationId(), q);
    }

    private boolean contains(String v, String q) {
        return v != null && v.toLowerCase(Locale.ROOT).contains(q);
    }

    private UnifiedAuditEvent fromLocalEntity(AuditEventEntity e) {
        return new UnifiedAuditEvent(
                e.getId() != null ? e.getId().toString() : null,
                "project-service",
                e.getWorkspaceId() != null ? e.getWorkspaceId().toString() : null,
                e.getOrganizationId() != null ? e.getOrganizationId().toString() : null,
                e.getActorUserId(),
                e.getEventType(),
                e.getEntityType(),
                e.getEntityId(),
                e.getAction(),
                e.getOutcome(),
                e.getCorrelationId(),
                e.getTraceId(),
                e.getMetadata(),
                e.getCreatedAt()
        );
    }

    private UnifiedAuditEvent fromRemoteMap(String serviceName, Map<String, Object> m) {
        Instant ts = null;
        Object rawCreated = m.get("createdAt");
        if (rawCreated instanceof String s && !s.isBlank()) {
            try {
                ts = Instant.parse(s);
            } catch (Exception ignored) {}
        } else if (rawCreated instanceof Number n) {
            // epoch seconds or millis from Jackson Instant serialization if numeric
            long v = n.longValue();
            ts = v > 10_000_000_000L ? Instant.ofEpochMilli(v) : Instant.ofEpochSecond(v);
        }
        return new UnifiedAuditEvent(
                str(m.get("id")),
                serviceName,
                str(m.get("workspaceId")),
                str(m.get("organizationId")),
                str(m.get("actorUserId")),
                str(m.get("eventType")),
                str(m.get("entityType")),
                str(m.get("entityId")),
                str(m.get("action")),
                str(m.get("outcome")),
                str(m.get("correlationId")),
                str(m.get("traceId")),
                m.get("metadata"),
                ts
        );
    }

    private String str(Object o) {
        return o != null ? o.toString() : null;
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
