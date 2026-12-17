package com.forgeai.project.infrastructure.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.exception.MembershipVerificationException;
import com.forgeai.project.infrastructure.client.dto.RemoteMemberAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentMembersDto;
import com.forgeai.project.infrastructure.metrics.ProjectMetrics;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/**
 * IdentityServiceClient — synchronous fail-closed client for verifying live
 * organization membership, active status, team scope, and task assignment permissions.
 */
@Slf4j
@Component
public class IdentityServiceClient {

    private final String baseUrl;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final SimpleCircuitBreaker circuitBreaker =
            new SimpleCircuitBreaker("identity-service", 3, Duration.ofSeconds(30));

    @Value("${forgeai.security.internal-secret:}")
    private String internalSecret = "";

    public void setInternalSecret(String internalSecret) {
        this.internalSecret = internalSecret != null ? internalSecret.trim() : "";
    }

    public IdentityServiceClient(
            @Value("${services.identity.url:http://localhost:8081}") String baseUrl,
            ObjectMapper objectMapper) {
        this(baseUrl, objectMapper, null, null);
    }

    @Autowired
    public IdentityServiceClient(
            @Value("${services.identity.url:http://localhost:8081}") String baseUrl,
            ObjectMapper objectMapper,
            @Autowired(required = false) CircuitBreakerRegistry registry,
            @Autowired(required = false) ProjectMetrics metrics) {
        this.baseUrl = baseUrl != null ? baseUrl.replaceAll("/+$", "") : "http://localhost:8081";
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .build();
        if (registry != null) {
            registry.register(circuitBreaker);
        }
        if (metrics != null) {
            circuitBreaker.setListeners(
                    metrics::recordCircuitBreakerOpen,
                    metrics::recordCircuitBreakerFastFail,
                    state -> metrics.updateCircuitBreakerState(
                            "identity-service",
                            state == SimpleCircuitBreaker.State.OPEN ? 2
                                    : state == SimpleCircuitBreaker.State.HALF_OPEN ? 1 : 0)
            );
        }
    }

    public boolean isUnavailable() {
        return circuitBreaker.isOpen();
    }

    public RemoteOrganizationAssignmentContextDto getOrganizationAssignmentContext(
            UUID organizationId,
            UUID actorUserId,
            UUID assigneeUserId,
            UUID teamId) {
        if (organizationId == null || actorUserId == null) {
            throw new AccessDeniedException("Organization and acting user context are required");
        }
        StringBuilder path = new StringBuilder("/internal/v1/organizations/")
                .append(organizationId)
                .append("/assignment-context?actorUserId=")
                .append(URLEncoder.encode(actorUserId.toString(), StandardCharsets.UTF_8));
        if (assigneeUserId != null) {
            path.append("&assigneeUserId=").append(URLEncoder.encode(assigneeUserId.toString(), StandardCharsets.UTF_8));
        }
        if (teamId != null) {
            path.append("&teamId=").append(URLEncoder.encode(teamId.toString(), StandardCharsets.UTF_8));
        }
        return executeGet(path.toString(), RemoteOrganizationAssignmentContextDto.class,
                "Unable to verify organization membership and task assignment permissions right now.");
    }

    public RemoteOrganizationAssignmentMembersDto getOrganizationAssignmentMembers(
            UUID organizationId,
            UUID actorUserId,
            UUID teamId) {
        if (organizationId == null || actorUserId == null) {
            throw new AccessDeniedException("Organization and acting user context are required");
        }
        StringBuilder path = new StringBuilder("/internal/v1/organizations/")
                .append(organizationId)
                .append("/assignment-members?actorUserId=")
                .append(URLEncoder.encode(actorUserId.toString(), StandardCharsets.UTF_8));
        if (teamId != null) {
            path.append("&teamId=").append(URLEncoder.encode(teamId.toString(), StandardCharsets.UTF_8));
        }
        return executeGet(path.toString(), RemoteOrganizationAssignmentMembersDto.class,
                "Unable to load eligible organization teammates right now.");
    }

    public RemoteMemberAssignmentContextDto getUserAssignmentProfile(UUID userId) {
        if (userId == null) {
            throw new AccessDeniedException("User context is required");
        }
        return executeGet("/internal/v1/users/" + userId + "/assignment-profile",
                RemoteMemberAssignmentContextDto.class,
                "Unable to verify user identity right now.");
    }

    public java.util.List<java.util.Map<String, Object>> listAuditEvents(UUID workspaceId, UUID organizationId, int limit) {
        if (workspaceId == null && organizationId == null) {
            return java.util.Collections.emptyList();
        }
        return circuitBreaker.execute(() -> {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/internal/operations/audit-events?limit=" + Math.max(1, Math.min(limit, 200))))
                    .header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(3))
                    .GET();
            if (internalSecret != null && !internalSecret.isBlank()) {
                builder.header("X-ForgeAI-Internal", internalSecret);
            }
            if (organizationId != null) {
                builder.header("X-Org-Id", organizationId.toString());
                builder.header("X-Organization-Id", organizationId.toString());
            }
            if (workspaceId != null) {
                builder.header("X-Workspace-Id", workspaceId.toString());
            }
            String corrId = MDC.get("correlationId");
            if (corrId != null && !corrId.isBlank()) {
                builder.header("X-Correlation-Id", corrId);
            }
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                return objectMapper.readValue(response.body(), new com.fasterxml.jackson.core.type.TypeReference<java.util.List<java.util.Map<String, Object>>>() {});
            }
            if (response.statusCode() >= 500 || response.statusCode() == 429) {
                throw new IllegalStateException("Identity audit-events returned HTTP " + response.statusCode());
            }
            return java.util.Collections.<java.util.Map<String, Object>>emptyList();
        }, java.util.Collections.emptyList());
    }

    private <T> T executeGet(String path, Class<T> responseType, String unavailableMessage) {
        CallOutcome<T> outcome = circuitBreaker.execute(() -> {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(5))
                    .GET();
            if (internalSecret != null && !internalSecret.isBlank()) {
                builder.header("X-ForgeAI-Internal", internalSecret);
            }
            String corrId = MDC.get("correlationId");
            if (corrId != null && !corrId.isBlank()) {
                builder.header("X-Correlation-Id", corrId);
            }

            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                return CallOutcome.success(objectMapper.readValue(response.body(), responseType));
            }
            if (status == 403) {
                return CallOutcome.rejected(new AccessDeniedException(
                        "You do not have active organization membership or permission to access assignment data."));
            }
            if (status == 404) {
                return CallOutcome.rejected(new AccessDeniedException(
                        "Organization or target scope is inactive or could not be verified."));
            }
            throw new IllegalStateException("Identity service returned HTTP " + status + " for " + path);
        }, null);

        if (outcome == null) {
            throw new MembershipVerificationException(unavailableMessage + " Please try again shortly.");
        }
        if (outcome.rejection() != null) {
            throw outcome.rejection();
        }
        return outcome.value();
    }

    private record CallOutcome<T>(T value, RuntimeException rejection) {
        static <T> CallOutcome<T> success(T value) {
            return new CallOutcome<>(value, null);
        }

        static <T> CallOutcome<T> rejected(RuntimeException rejection) {
            return new CallOutcome<>(null, rejection);
        }
    }
}
