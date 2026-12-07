package com.forgeai.project;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.exception.MembershipVerificationException;
import com.forgeai.project.infrastructure.client.CircuitBreakerRegistry;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentMembersDto;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdentityServiceClientBoundaryTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Sends X-ForgeAI-Internal shared secret and deserializes assignment context and members over HTTP")
    void sendsAttestedHeaderAndDeserializesResponses() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID assigneeId = UUID.randomUUID();
        String expectedSecret = "forgeai-dev-internal-secret";
        AtomicReference<String> seenHeader = new AtomicReference<>();

        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/internal/v1/organizations/" + orgId + "/assignment-context", exchange -> {
            seenHeader.set(exchange.getRequestHeaders().getFirst("X-ForgeAI-Internal"));
            String json = """
                    {
                      "organizationId": "%s",
                      "teamId": null,
                      "teamScopeValid": true,
                      "actor": {
                        "userId": "%s",
                        "username": "pmuser",
                        "email": "pm@forge.ai",
                        "firstName": "Pat",
                        "lastName": "Manager",
                        "displayName": "Pat Manager",
                        "userStatus": "ACTIVE",
                        "activeOrgMember": true,
                        "membershipStatus": "ACTIVE",
                        "roleName": "PROJECT_MANAGER",
                        "teamRoleName": null,
                        "teamMember": false,
                        "effectivePermissions": ["PROJECT_READ", "PROJECT_UPDATE", "TASK_ASSIGN"],
                        "canAssignTasks": true,
                        "canCreateTasks": true,
                        "canReceiveTasks": true
                      },
                      "assignee": {
                        "userId": "%s",
                        "username": "devuser",
                        "email": "dev@forge.ai",
                        "firstName": "Dana",
                        "lastName": "Dev",
                        "displayName": "Dana Dev",
                        "userStatus": "ACTIVE",
                        "activeOrgMember": true,
                        "membershipStatus": "ACTIVE",
                        "roleName": "DEVELOPER",
                        "teamRoleName": null,
                        "teamMember": false,
                        "effectivePermissions": ["PROJECT_READ", "PROJECT_UPDATE"],
                        "canAssignTasks": false,
                        "canCreateTasks": true,
                        "canReceiveTasks": true
                      }
                    }
                    """.formatted(orgId, actorId, assigneeId);
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.createContext("/internal/v1/organizations/" + orgId + "/assignment-members", exchange -> {
            seenHeader.set(exchange.getRequestHeaders().getFirst("X-ForgeAI-Internal"));
            String json = """
                    {
                      "organizationId": "%s",
                      "teamId": null,
                      "teamScopeValid": true,
                      "canAssign": true,
                      "canCreateTasks": true,
                      "members": [
                        {
                          "userId": "%s",
                          "username": "devuser",
                          "email": "dev@forge.ai",
                          "firstName": "Dana",
                          "lastName": "Dev",
                          "displayName": "Dana Dev",
                          "userStatus": "ACTIVE",
                          "activeOrgMember": true,
                          "membershipStatus": "ACTIVE",
                          "roleName": "DEVELOPER",
                          "teamRoleName": null,
                          "teamMember": false,
                          "effectivePermissions": ["PROJECT_READ", "PROJECT_UPDATE"],
                          "canAssignTasks": false,
                          "canCreateTasks": true,
                          "canReceiveTasks": true
                        }
                      ]
                    }
                    """.formatted(orgId, assigneeId);
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        String baseUrl = "http://localhost:" + server.getAddress().getPort();
        IdentityServiceClient client = new IdentityServiceClient(
                baseUrl, new ObjectMapper(), new CircuitBreakerRegistry(), null);
        client.setInternalSecret(expectedSecret);

        RemoteOrganizationAssignmentContextDto ctx = client.getOrganizationAssignmentContext(orgId, actorId, assigneeId, null);
        assertThat(seenHeader.get()).isEqualTo(expectedSecret);
        assertThat(ctx.actor().canAssignTasks()).isTrue();
        assertThat(ctx.assignee().displayName()).isEqualTo("Dana Dev");

        RemoteOrganizationAssignmentMembersDto members = client.getOrganizationAssignmentMembers(orgId, actorId, null);
        assertThat(members.canAssign()).isTrue();
        assertThat(members.members()).hasSize(1);
        assertThat(members.members().get(0).roleName()).isEqualTo("DEVELOPER");
    }

    @Test
    @DisplayName("403/404 propagate as AccessDeniedException without tripping circuit breaker; 5xx trips and throws 503 MembershipVerificationException")
    void distinguishesDomainRejectionFromDownstreamFailure() throws IOException {
        UUID orgId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/internal/v1/organizations/" + orgId + "/assignment-members", exchange -> {
            exchange.sendResponseHeaders(403, -1);
            exchange.close();
        });
        server.createContext("/internal/v1/organizations/" + orgId + "/assignment-context", exchange -> {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();

        CircuitBreakerRegistry registry = new CircuitBreakerRegistry();
        IdentityServiceClient client = new IdentityServiceClient(
                "http://localhost:" + server.getAddress().getPort(), new ObjectMapper(), registry, null);

        // Repeated 403 domain rejections do NOT trip the circuit breaker
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> client.getOrganizationAssignmentMembers(orgId, actorId, null))
                    .isInstanceOf(AccessDeniedException.class);
        }
        assertThat(client.isUnavailable()).isFalse();

        // Repeated 500 server failures fail closed with MembershipVerificationException and open the circuit
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> client.getOrganizationAssignmentContext(orgId, actorId, null, null))
                    .isInstanceOf(MembershipVerificationException.class);
        }
        assertThat(client.isUnavailable()).isTrue();
    }
}
