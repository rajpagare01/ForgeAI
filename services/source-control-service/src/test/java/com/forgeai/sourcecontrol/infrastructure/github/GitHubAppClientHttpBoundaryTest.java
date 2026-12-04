package com.forgeai.sourcecontrol.infrastructure.github;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GitHubAppClientHttpBoundaryTest {

    @Mock
    private HttpClient httpClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private GitHubAppClient createClient() {
        GitHubAppConfig config = new GitHubAppConfig(9999L, generateRsaKey(), "webhook-secret");
        return new GitHubAppClient(config, objectMapper, httpClient);
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<String> mockResponse(int statusCode, String body, Map<String, List<String>> headers) {
        HttpResponse<String> resp = mock(HttpResponse.class);
        when(resp.statusCode()).thenReturn(statusCode);
        when(resp.body()).thenReturn(body);
        when(resp.headers()).thenReturn(HttpHeaders.of(headers, (k, v) -> true));
        return resp;
    }

    @Test
    @DisplayName("HTTP-client boundary: primary 403 rate limit (x-ratelimit-remaining: 0) throws GitHubRateLimitException like 429")
    void rateLimited403WithZeroRemainingMapsToGitHubRateLimitExceptionWithoutClearingTokenCache() throws Exception {
        GitHubAppClient client = createClient();
        AtomicInteger tokenCalls = new AtomicInteger();

        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(inv -> {
            HttpRequest req = inv.getArgument(0);
            if (req.uri().getPath().contains("/access_tokens")) {
                tokenCalls.incrementAndGet();
                return mockResponse(201, "{\"token\":\"ghs_tok\",\"expires_at\":\"2099-01-01T00:00:00Z\"}", Map.of());
            }
            return mockResponse(
                    403,
                    "{\"message\":\"API rate limit exceeded for installation.\"}",
                    Map.of(
                            "x-ratelimit-remaining", List.of("0"),
                            "x-ratelimit-reset", List.of("1999999999"),
                            "retry-after", List.of("1")
                    ));
        });

        assertThatThrownBy(() -> client.listBranches(123L, "rajpagare01/ForgeAI"))
                .isInstanceOf(GitHubRateLimitException.class)
                .hasMessageContaining("HTTP 403");

        // Token cache must not be cleared on rate limit (only 1 token fetch even with GET retry)
        assertThat(tokenCalls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("HTTP-client boundary: secondary 403 rate limit body maps to GitHubRateLimitException consistently with 429")
    void secondaryRateLimited403And429MapConsistentlyToGitHubRateLimitException() throws Exception {
        GitHubAppClient client = createClient();

        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(inv -> {
            HttpRequest req = inv.getArgument(0);
            if (req.uri().getPath().contains("/access_tokens")) {
                return mockResponse(201, "{\"token\":\"ghs_tok\",\"expires_at\":\"2099-01-01T00:00:00Z\"}", Map.of());
            }
            if (req.uri().getPath().contains("/branches")) {
                return mockResponse(
                        403,
                        "{\"message\":\"You have exceeded a secondary rate limit. Please wait a few minutes before you try again.\"}",
                        Map.of("x-ratelimit-remaining", List.of("4990"), "retry-after", List.of("1")));
            }
            return mockResponse(
                    429,
                    "{\"message\":\"Too Many Requests\"}",
                    Map.of("x-ratelimit-remaining", List.of("0"), "retry-after", List.of("1")));
        });

        assertThatThrownBy(() -> client.listBranches(123L, "rajpagare01/ForgeAI"))
                .isInstanceOf(GitHubRateLimitException.class)
                .hasMessageContaining("HTTP 403");

        assertThatThrownBy(() -> client.listPullRequests(123L, "rajpagare01/ForgeAI"))
                .isInstanceOf(GitHubRateLimitException.class)
                .hasMessageContaining("HTTP 429");
    }

    @Test
    @DisplayName("HTTP-client boundary: genuine permission-denied 403 stays GitHubAccessDeniedException and clears token cache")
    void genuinePermissionDenied403ThrowsAccessDeniedAndClearsTokenCache() throws Exception {
        GitHubAppClient client = createClient();
        AtomicInteger tokenCalls = new AtomicInteger();

        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(inv -> {
            HttpRequest req = inv.getArgument(0);
            if (req.uri().getPath().contains("/access_tokens")) {
                tokenCalls.incrementAndGet();
                return mockResponse(201, "{\"token\":\"ghs_tok\",\"expires_at\":\"2099-01-01T00:00:00Z\"}", Map.of());
            }
            return mockResponse(
                    403,
                    "{\"message\":\"Resource not accessible by integration\"}",
                    Map.of("x-ratelimit-remaining", List.of("4999"), "x-ratelimit-reset", List.of("1999999999")));
        });

        assertThatThrownBy(() -> client.listBranches(123L, "rajpagare01/ForgeAI"))
                .isInstanceOf(GitHubAccessDeniedException.class)
                .hasMessageContaining("Resource not accessible by integration");

        // Second call must re-fetch installation token because genuine 403 clears tokenCache
        assertThatThrownBy(() -> client.listBranches(123L, "rajpagare01/ForgeAI"))
                .isInstanceOf(GitHubAccessDeniedException.class);
        assertThat(tokenCalls.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("HTTP-client boundary: isolated 403 signals (x-ratelimit-remaining:0, Retry-After-only, body-only), reset wait, and getFileContent share mapping")
    void isolatedRateLimitSignalsResetWaitAndFileContentMappingWorkConsistently() throws Exception {
        Clock fixedClock = Clock.fixed(Instant.ofEpochSecond(1_700_000_000L), ZoneOffset.UTC);
        List<Long> sleeps = new ArrayList<>();
        GitHubAppConfig config = new GitHubAppConfig(9999L, generateRsaKey(), "webhook-secret");
        GitHubAppClient client = new GitHubAppClient(config, objectMapper, httpClient, null, null, fixedClock, sleeps::add);

        AtomicInteger branchCallCount = new AtomicInteger();
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(inv -> {
            HttpRequest req = inv.getArgument(0);
            String path = req.uri().getPath();
            if (path.contains("/access_tokens")) {
                return mockResponse(201, "{\"token\":\"ghs_tok\",\"expires_at\":\"2099-01-01T00:00:00Z\"}", Map.of());
            }
            if (path.endsWith("/branches")) {
                int n = branchCallCount.incrementAndGet();
                if (n <= 2) {
                    // Case A: ONLY x-ratelimit-remaining: 0 with x-ratelimit-reset = now + 3s (no retry-after, non-rate-limit body)
                    return mockResponse(
                            403,
                            "{\"message\":\"Forbidden\"}",
                            Map.of(
                                    "x-ratelimit-remaining", List.of("0"),
                                    "x-ratelimit-reset", List.of("1700000003")
                            ));
                }
                if (n == 3) {
                    // Case B: Retry-After: 60 -> must NOT issue a premature retry; throws immediately honoring 60s wait
                    return mockResponse(
                            403,
                            "{\"message\":\"Forbidden\"}",
                            Map.of("x-ratelimit-remaining", List.of("4990"), "retry-after", List.of("60")));
                }
                // Case C: body-only secondary rate limit without retry-after & non-zero remaining
                return mockResponse(
                        403,
                        "{\"message\":\"You have exceeded a secondary rate limit\"}",
                        Map.of("x-ratelimit-remaining", List.of("4990")));
            }
            if (path.contains("/contents/rate-limited.txt")) {
                return mockResponse(
                        403,
                        "{\"message\":\"API rate limit exceeded\"}",
                        Map.of("x-ratelimit-remaining", List.of("0"), "retry-after", List.of("30")));
            }
            if (path.contains("/contents/denied.txt")) {
                return mockResponse(
                        403,
                        "{\"message\":\"Resource not accessible by integration\"}",
                        Map.of("x-ratelimit-remaining", List.of("4999")));
            }
            if (path.contains("/contents/too-many.txt")) {
                return mockResponse(
                        429,
                        "{\"message\":\"Too Many Requests\"}",
                        Map.of("retry-after", List.of("45")));
            }
            return mockResponse(404, "{\"message\":\"Not Found\"}", Map.of());
        });

        // Case A: remaining=0 + reset=now+3s sleeps 3000ms once, then throws with wait=3s
        assertThatThrownBy(() -> client.listBranches(123L, "rajpagare01/ForgeAI"))
                .isInstanceOf(GitHubRateLimitException.class)
                .satisfies(ex -> {
                    GitHubRateLimitException rle = (GitHubRateLimitException) ex;
                    assertThat(rle.getRetryAfterSeconds()).isEqualTo(3L);
                    assertThat(rle.getRemainingQuota()).isEqualTo(0);
                    assertThat(rle.getResetTimestamp()).isEqualTo(1_700_000_003L);
                });
        assertThat(sleeps).containsExactly(3000L);
        assertThat(branchCallCount.get()).isEqualTo(2);

        // Case B: Retry-After: 60 exceeds inline backoff cap -> does not retry prematurely before 60s
        sleeps.clear();
        assertThatThrownBy(() -> client.listBranches(123L, "rajpagare01/ForgeAI"))
                .isInstanceOf(GitHubRateLimitException.class)
                .satisfies(ex -> assertThat(((GitHubRateLimitException) ex).getRetryAfterSeconds()).isEqualTo(60L));
        assertThat(sleeps).isEmpty();
        assertThat(branchCallCount.get()).isEqualTo(3);

        // Case C: Secondary rate limit detected from error message alone (remaining 4990, no Retry-After)
        assertThatThrownBy(() -> client.listBranches(123L, "rajpagare01/ForgeAI"))
                .isInstanceOf(GitHubRateLimitException.class)
                .satisfies(ex -> {
                    GitHubRateLimitException rle = (GitHubRateLimitException) ex;
                    assertThat(rle.getRetryAfterSeconds()).isEqualTo(2L);
                    assertThat(rle.getRemainingQuota()).isEqualTo(4990);
                });

        // getFileContent uses same executeRaw classification for 403 rate-limit, 429, and genuine 403
        assertThatThrownBy(() -> client.getFileContent(123L, "rajpagare01/ForgeAI", "rate-limited.txt", "main"))
                .isInstanceOf(GitHubRateLimitException.class)
                .satisfies(ex -> assertThat(((GitHubRateLimitException) ex).getRetryAfterSeconds()).isEqualTo(30L));

        assertThatThrownBy(() -> client.getFileContent(123L, "rajpagare01/ForgeAI", "too-many.txt", "main"))
                .isInstanceOf(GitHubRateLimitException.class)
                .satisfies(ex -> assertThat(((GitHubRateLimitException) ex).getRetryAfterSeconds()).isEqualTo(45L));

        assertThatThrownBy(() -> client.getFileContent(123L, "rajpagare01/ForgeAI", "denied.txt", "main"))
                .isInstanceOf(GitHubAccessDeniedException.class)
                .hasMessageContaining("HTTP 403");
    }

    private static String generateRsaKey() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            String base64 = Base64.getEncoder().encodeToString(gen.generateKeyPair().getPrivate().getEncoded());
            return "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----";
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
