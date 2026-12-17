package com.forgeai.identity.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.identity.domain.model.PermissionCode;
import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.PermissionJpaEntity;
import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.RoleJpaEntity;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.PermissionRepository;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.RoleRepository;
import com.forgeai.identity.notification.persistence.OutboundWebhookJpaEntity;
import com.forgeai.identity.notification.persistence.SpringDataOutboundWebhookDeliveryRepository;
import com.forgeai.identity.notification.persistence.SpringDataOutboundWebhookRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.net.InetAddress;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:identitynotifdb;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=KEY",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.flyway.enabled=false",
        "forgeai.rabbitmq.enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
@ActiveProfiles({"test"})
class NotificationAndWebhookSsrfTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private NotificationDomainEventListener eventListener;

    @Autowired
    private SpringDataOutboundWebhookRepository webhookRepository;

    @Autowired
    private SpringDataOutboundWebhookDeliveryRepository deliveryRepository;

    @Autowired
    private com.forgeai.identity.application.port.out.WorkspaceRepository workspaceRepository;

    @Autowired
    private com.forgeai.identity.application.service.AuthorizationService authorizationService;

    @Autowired
    private com.forgeai.identity.infrastructure.security.TokenEncryptor tokenEncryptor;

    @Autowired
    private PermissionRepository permissionRepository;

    @Autowired
    private RoleRepository roleRepository;

    @BeforeEach
    void seedRoles() {
        if (roleRepository.findByOrganizationIdIsNullAndName("OWNER").isPresent()) {
            return;
        }
        Set<PermissionJpaEntity> allPerms = new HashSet<>();
        for (PermissionCode pc : PermissionCode.values()) {
            PermissionJpaEntity perm = permissionRepository.findByCode(pc.getValue())
                    .orElseGet(() -> {
                        PermissionJpaEntity p = new PermissionJpaEntity();
                        p.setResource("SYSTEM");
                        p.setAction("ALL");
                        p.setCode(pc.getValue());
                        p.setDescription(pc.getValue());
                        return permissionRepository.save(p);
                    });
            allPerms.add(perm);
        }
        for (String roleName : List.of("OWNER", "ADMIN", "VIEWER")) {
            RoleJpaEntity role = new RoleJpaEntity();
            role.setName(roleName);
            role.setDescription(roleName);
            role.setScope("ORGANIZATION");
            role.setSystemDefined(true);
            role.setCreatedAt(Instant.now());
            role.setUpdatedAt(Instant.now());
            role.setPermissions("VIEWER".equals(roleName) ? Set.of() : new HashSet<>(allPerms));
            roleRepository.save(role);
        }
    }

    @Test
    void ssrfValidatorBlocksMetadataLoopbackPrivateIpsAndDnsRebinding() {
        List<String> blocked = List.of(
                "http://169.254.169.254/latest/meta-data/",
                "http://127.0.0.1:8080/internal",
                "http://localhost:8081/api",
                "http://10.0.0.42/hook",
                "http://192.168.1.10/hook",
                "http://172.16.0.10/hook",
                "http://[::1]:8080/hook",
                "http://metadata.google.internal/computeMetadata/v1/",
                "file:///etc/passwd",
                "https://user:pass@public.example.com/hook"
        );
        for (String badUrl : blocked) {
            assertThatThrownBy(() -> SsrfUrlValidator.validateExternalWebhookUrl(badUrl))
                    .as("Expected SSRF rejection for %s", badUrl)
                    .isInstanceOf(IllegalArgumentException.class);
        }

        SsrfUrlValidator.DnsResolver privateResolver = host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{10, 0, 0, 5})};
        assertThatThrownBy(() -> SsrfUrlValidator.validateExternalWebhookUrl("https://evil.rebind.example/hook", privateResolver))
                .isInstanceOf(IllegalArgumentException.class);

        SsrfUrlValidator.DnsResolver publicResolver = host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})};
        assertThat(SsrfUrlValidator.validateExternalWebhookUrl("https://hooks.example.com/forgeai", publicResolver).toString())
                .isEqualTo("https://hooks.example.com/forgeai");
    }

    @Test
    @SuppressWarnings("unchecked")
    void outboundWebhookDispatcherSignsPayloadAndRetriesTransientFailures() throws Exception {
        UUID wsId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        String secret = "whsec_unit_test_secret";

        OutboundWebhookJpaEntity saved = webhookRepository.save(OutboundWebhookJpaEntity.builder()
                .workspaceId(wsId)
                .organizationId(orgId)
                .url("https://hooks.example.com/forgeai")
                .secretEncrypted(tokenEncryptor.encrypt(secret))
                .eventsJson("[\"QUALITY_GATE_EVALUATED\"]")
                .active(true)
                .build());

        HttpClient mockClient = mock(HttpClient.class);
        AtomicInteger callCount = new AtomicInteger(0);
        List<HttpRequest> capturedRequests = new ArrayList<>();

        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(inv -> {
            HttpRequest req = inv.getArgument(0);
            capturedRequests.add(req);
            int attempt = callCount.incrementAndGet();
            HttpResponse<String> resp = mock(HttpResponse.class);
            when(resp.statusCode()).thenReturn(attempt == 1 ? 503 : 200);
            when(resp.body()).thenReturn("ok");
            return resp;
        });

        SsrfUrlValidator.DnsResolver publicDns = host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})};
        OutboundWebhookService service = new OutboundWebhookService(
                webhookRepository, deliveryRepository, workspaceRepository,
                authorizationService, tokenEncryptor, objectMapper, mockClient, publicDns);

        service.dispatchEvent(wsId, orgId, "QUALITY_GATE_EVALUATED", Map.of("status", "FAILED", "policyName", "Prod Gate"));

        assertThat(callCount.get()).isEqualTo(2);
        String sigHeader = capturedRequests.get(0).headers().firstValue("X-ForgeAI-Signature-256").orElse("");
        assertThat(sigHeader).startsWith("sha256=");

        var deliveries = deliveryRepository.findByWebhookIdOrderByDeliveredAtDesc(saved.getId(), PageRequest.of(0, 10));
        assertThat(deliveries).hasSize(1);
        assertThat(deliveries.get(0).getStatusCode()).isEqualTo(200);
        assertThat(deliveries.get(0).getAttempts()).isEqualTo(2);
    }

    @Test
    void notificationsAndWebhooksEndToEndTenantIsolationAndEventRouting() throws Exception {
        String s1 = UUID.randomUUID().toString().substring(0, 8);
        String s2 = UUID.randomUUID().toString().substring(0, 8);

        // Register & login user1 (author) and user2 (mentioned recipient)
        MvcResult u1Reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "u1-" + s1 + "@forgeai.test", "username", "alice_" + s1,
                                "password", "Password123!", "firstName", "Alice", "lastName", "One"))))
                .andExpect(status().isCreated()).andReturn();
        UUID user1Id = UUID.fromString(objectMapper.readTree(u1Reg.getResponse().getContentAsString()).get("id").asText());

        MvcResult u2Reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "u2-" + s2 + "@forgeai.test", "username", "bob_" + s2,
                                "password", "Password123!", "firstName", "Bob", "lastName", "Two"))))
                .andExpect(status().isCreated()).andReturn();
        UUID user2Id = UUID.fromString(objectMapper.readTree(u2Reg.getResponse().getContentAsString()).get("id").asText());

        MvcResult l1 = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("identifier", "alice_" + s1, "password", "Password123!"))))
                .andExpect(status().isOk()).andReturn();
        String token1 = objectMapper.readTree(l1.getResponse().getContentAsString()).get("accessToken").asText();

        MvcResult l2 = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("identifier", "bob_" + s2, "password", "Password123!"))))
                .andExpect(status().isOk()).andReturn();
        String token2 = objectMapper.readTree(l2.getResponse().getContentAsString()).get("accessToken").asText();

        // Outbound webhook controller rejects SSRF targets
        mockMvc.perform(post("/api/v1/webhooks/outbound")
                        .header("Authorization", "Bearer " + token1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "url", "http://169.254.169.254/latest/meta-data",
                                "events", List.of("TASK_COMMENTED")
                        ))))
                .andExpect(status().isBadRequest());

        // Event listener creates mention notification for bob & reset alert without leaking raw token
        UUID orgId = UUID.randomUUID();
        UUID projId = UUID.randomUUID();
        String commentEventJson = objectMapper.writeValueAsString(Map.of(
                "eventType", "TASK_COMMENTED",
                "payload", Map.of(
                        "commentId", UUID.randomUUID(),
                        "taskId", UUID.randomUUID(),
                        "projectId", projId,
                        "workspaceId", orgId,
                        "organizationId", orgId,
                        "taskKey", "FRG-42",
                        "authorId", user1Id,
                        "mentions", List.of("bob_" + s2)
                )
        ));
        eventListener.handleRawJsonEvent(commentEventJson);

        String secretResetToken = "top-secret-reset-token-do-not-expose";
        String resetEventJson = objectMapper.writeValueAsString(Map.of(
                "eventType", "PASSWORD_RESET_REQUESTED",
                "payload", Map.of(
                        "userId", user2Id,
                        "email", "u2-" + s2 + "@forgeai.test",
                        "resetToken", secretResetToken
                )
        ));
        eventListener.handleRawJsonEvent(resetEventJson);

        // Bob lists notifications and does not see secretResetToken
        MvcResult bobNotifs = mockMvc.perform(get("/api/v1/notifications")
                        .header("Authorization", "Bearer " + token2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(2))
                .andReturn();
        String bodyStr = bobNotifs.getResponse().getContentAsString();
        assertThat(bodyStr).doesNotContain(secretResetToken);

        String notifId = objectMapper.readTree(bodyStr).get("items").get(0).get("id").asText();

        // Alice cannot mark Bob's notification read (403)
        mockMvc.perform(patch("/api/v1/notifications/" + notifId + "/read")
                        .header("Authorization", "Bearer " + token1))
                .andExpect(status().isForbidden());

        // Bob marks single read then read-all
        mockMvc.perform(patch("/api/v1/notifications/" + notifId + "/read")
                        .header("Authorization", "Bearer " + token2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readAt").isNotEmpty());

        mockMvc.perform(post("/api/v1/notifications/read-all")
                        .header("Authorization", "Bearer " + token2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.markedRead").value(1));

        // Update notification preferences (validates SSRF on Slack webhook too)
        mockMvc.perform(put("/api/v1/notifications/preferences")
                        .header("Authorization", "Bearer " + token2)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "preferences", List.of(Map.of(
                                        "channel", "SLACK",
                                        "eventType", "TASK_COMMENTED",
                                        "enabled", false,
                                        "webhookUrl", "http://127.0.0.1:9999/slack"
                                ))
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/v1/notifications/preferences")
                        .header("Authorization", "Bearer " + token2)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "preferences", List.of(Map.of(
                                        "channel", "IN_APP",
                                        "eventType", "TASK_COMMENTED",
                                        "enabled", true
                                ))
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].channel").value("IN_APP"));
    }
}
