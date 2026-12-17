package com.forgeai.gateway.security;

import com.forgeai.gateway.filter.GatewayTenantFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.data.redis.core.ReactiveRedisOperations;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ApiKeyGatewayAuthTest {

    @Test
    @DisplayName("isPublicRoute permits forgot-password, reset-password, mfa challenge, sso discover but keeps /webhooks/outbound protected")
    void publicRoutesUpdatedForIam() {
        assertThat(GatewayTenantFilter.isPublicRoute(MockServerHttpRequest.post("/api/v1/auth/forgot-password").build())).isTrue();
        assertThat(GatewayTenantFilter.isPublicRoute(MockServerHttpRequest.post("/api/v1/auth/reset-password").build())).isTrue();
        assertThat(GatewayTenantFilter.isPublicRoute(MockServerHttpRequest.post("/api/v1/auth/mfa/challenge").build())).isTrue();
        assertThat(GatewayTenantFilter.isPublicRoute(MockServerHttpRequest.get("/api/v1/auth/sso/discover?domain=acme.test").build())).isTrue();
        assertThat(GatewayTenantFilter.isPublicRoute(MockServerHttpRequest.post("/api/v1/webhooks/github").build())).isTrue();
        assertThat(GatewayTenantFilter.isPublicRoute(MockServerHttpRequest.post("/api/v1/webhooks/outbound").build())).isFalse();
    }

    @Test
    @DisplayName("X-API-Key verifies via identity-service, caches in Redis, injects attested headers, and strips X-API-Key")
    @SuppressWarnings("unchecked")
    void apiKeyAuthVerifiesCachesAndPropagatesHeaders() {
        String userId = UUID.randomUUID().toString();
        String orgId = UUID.randomUUID().toString();
        String wsId = UUID.randomUUID().toString();
        String rawKey = "fai_abc12345_secretpayload1234567890";

        String verifyJson = String.format(
                "{\"valid\":true,\"keyId\":\"%s\",\"userId\":\"%s\",\"workspaceId\":\"%s\",\"organizationId\":\"%s\",\"scopes\":[\"PROJECT_READ\",\"PROJECT_UPDATE\"]}",
                UUID.randomUUID(), userId, wsId, orgId);

        ExchangeFunction exchangeFn = request -> Mono.just(
                ClientResponse.create(HttpStatus.OK)
                        .header("Content-Type", "application/json")
                        .body(verifyJson)
                        .build()
        );
        WebClient.Builder webClientBuilder = WebClient.builder().exchangeFunction(exchangeFn);

        ReactiveRedisOperations<String, String> redisOps = mock(ReactiveRedisOperations.class);
        ReactiveValueOperations<String, String> valueOps = mock(ReactiveValueOperations.class);
        when(redisOps.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(any())).thenReturn(Mono.empty());
        when(valueOps.set(any(), any(), any(Duration.class))).thenReturn(Mono.just(Boolean.TRUE));

        ApiKeyGatewayVerifier verifier = new ApiKeyGatewayVerifier(
                webClientBuilder, redisOps, "http://identity-service:8081", "test-internal-secret");

        GatewayTenantFilter filter = new GatewayTenantFilter(
                mock(ReactiveJwtDecoder.class), redisOps, WebClient.builder(), "test-internal-secret");
        filter.setApiKeyGatewayVerifier(verifier);

        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex);
            return Mono.empty();
        };

        MockServerHttpRequest req = MockServerHttpRequest.get("/api/v1/projects")
                .header("X-API-Key", rawKey)
                .header("X-User-Id", "attacker-spoof")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(req);

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        ServerWebExchange out = forwarded.get();
        assertThat(out).isNotNull();
        assertThat(out.getRequest().getHeaders().getFirst("X-User-Id")).isEqualTo(userId);
        assertThat(out.getRequest().getHeaders().getFirst("X-Org-Id")).isEqualTo(orgId);
        assertThat(out.getRequest().getHeaders().getFirst("X-Permissions")).isEqualTo("PROJECT_READ,PROJECT_UPDATE");
        assertThat(out.getRequest().getHeaders().getFirst("X-ForgeAI-Internal")).isEqualTo("test-internal-secret");
        assertThat(out.getRequest().getHeaders().containsKey("X-API-Key")).isFalse();

        verify(valueOps).set(eq(ApiKeyGatewayVerifier.CACHE_KEY_PREFIX + ApiKeyGatewayVerifier.sha256Hex(rawKey)), any(), eq(Duration.ofSeconds(60)));
    }
}
