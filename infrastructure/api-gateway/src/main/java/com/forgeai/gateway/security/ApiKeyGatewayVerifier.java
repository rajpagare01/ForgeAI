package com.forgeai.gateway.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ReactiveRedisOperations;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Verifies X-API-Key: fai_... headers against identity-service /internal/api-keys/verify
 * with a short 60-second Redis cache.
 */
@Component
public class ApiKeyGatewayVerifier {

    private static final Logger log = LoggerFactory.getLogger(ApiKeyGatewayVerifier.class);

    public static final String ATTR_VERIFIED_API_KEY = "forgeai.verifiedApiKey";
    public static final String CACHE_KEY_PREFIX = "gateway:apikey:";
    private static final Duration CACHE_TTL = Duration.ofSeconds(60);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final WebClient webClient;
    private final ReactiveRedisOperations<String, String> redisOperations;
    private final String internalSecret;

    public record VerifiedApiKeyContext(
            String userId,
            String workspaceId,
            String organizationId,
            List<String> scopes
    ) {}

    @Autowired
    public ApiKeyGatewayVerifier(
            WebClient.Builder webClientBuilder,
            @Autowired(required = false) ReactiveRedisOperations<String, String> redisOperations,
            @Value("${forgeai.services.identity-uri:${IDENTITY_SERVICE_URI:http://localhost:8081}}") String identityServiceUri,
            @Value("${forgeai.security.internal-secret:}") String internalSecret) {
        this.webClient = webClientBuilder.baseUrl(identityServiceUri).build();
        this.redisOperations = redisOperations;
        this.internalSecret = internalSecret != null ? internalSecret : "";
    }

    public Mono<VerifiedApiKeyContext> verify(String rawKey) {
        if (rawKey == null || !rawKey.startsWith("fai_") || rawKey.length() < 16) {
            return Mono.empty();
        }
        String trimmedKey = rawKey.trim();
        String cacheKey = CACHE_KEY_PREFIX + sha256Hex(trimmedKey);

        Mono<VerifiedApiKeyContext> cachedLookup = Mono.empty();
        if (redisOperations != null) {
            cachedLookup = redisOperations.opsForValue().get(cacheKey)
                    .flatMap(json -> {
                        VerifiedApiKeyContext ctx = parseContext(json);
                        return ctx != null ? Mono.just(ctx) : Mono.empty();
                    })
                    .onErrorResume(err -> Mono.empty());
        }

        return cachedLookup.switchIfEmpty(Mono.defer(() -> verifyRemoteAndCache(trimmedKey, cacheKey)));
    }

    private Mono<VerifiedApiKeyContext> verifyRemoteAndCache(String rawKey, String cacheKey) {
        return webClient.post()
                .uri("/internal/api-keys/verify")
                .header("X-ForgeAI-Internal", internalSecret)
                .bodyValue(Map.of("apiKey", rawKey))
                .retrieve()
                .bodyToMono(String.class)
                .timeout(Duration.ofSeconds(3))
                .flatMap(body -> {
                    VerifiedApiKeyContext ctx = parseVerifyResponse(body);
                    if (ctx == null) {
                        return Mono.empty();
                    }
                    if (redisOperations != null) {
                        String serialized = serializeContext(ctx);
                        if (serialized != null) {
                            return redisOperations.opsForValue().set(cacheKey, serialized, CACHE_TTL)
                                    .thenReturn(ctx)
                                    .onErrorReturn(ctx);
                        }
                    }
                    return Mono.just(ctx);
                })
                .onErrorResume(err -> {
                    log.warn("API key verification failed against identity-service: {}", err.getMessage());
                    return Mono.empty();
                });
    }

    private VerifiedApiKeyContext parseVerifyResponse(String json) {
        try {
            JsonNode root = OBJECT_MAPPER.readTree(json);
            if (!root.path("valid").asBoolean(false)) {
                return null;
            }
            return extractFields(root);
        } catch (Exception e) {
            return null;
        }
    }

    private VerifiedApiKeyContext parseContext(String json) {
        try {
            JsonNode root = OBJECT_MAPPER.readTree(json);
            return extractFields(root);
        } catch (Exception e) {
            return null;
        }
    }

    private VerifiedApiKeyContext extractFields(JsonNode root) {
        String userId = root.path("userId").asText(null);
        if (userId == null || userId.isBlank()) {
            return null;
        }
        String workspaceId = root.hasNonNull("workspaceId") ? root.get("workspaceId").asText() : null;
        String orgId = root.hasNonNull("organizationId") ? root.get("organizationId").asText() : null;
        List<String> scopes = new ArrayList<>();
        if (root.has("scopes") && root.get("scopes").isArray()) {
            root.get("scopes").forEach(n -> scopes.add(n.asText()));
        }
        return new VerifiedApiKeyContext(userId, workspaceId, orgId, scopes);
    }

    private String serializeContext(VerifiedApiKeyContext ctx) {
        try {
            return OBJECT_MAPPER.writeValueAsString(ctx);
        } catch (Exception e) {
            return null;
        }
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 failed", e);
        }
    }
}
