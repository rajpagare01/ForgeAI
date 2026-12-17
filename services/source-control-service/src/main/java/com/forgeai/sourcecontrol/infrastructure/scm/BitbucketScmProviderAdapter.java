package com.forgeai.sourcecontrol.infrastructure.scm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.port.ScmProviderPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Component
public class BitbucketScmProviderAdapter implements ScmProviderPort {

    private final String apiBaseUrl;
    private final String accessToken;
    private final String webhookSecret;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Autowired
    public BitbucketScmProviderAdapter(
            @Value("${forgeai.bitbucket.api-url:https://api.bitbucket.org/2.0}") String apiBaseUrl,
            @Value("${forgeai.bitbucket.token:}") String accessToken,
            @Value("${forgeai.bitbucket.webhook-secret:}") String webhookSecret,
            ObjectMapper objectMapper) {
        this(apiBaseUrl, accessToken, webhookSecret, objectMapper,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
    }

    public BitbucketScmProviderAdapter(
            String apiBaseUrl,
            String accessToken,
            String webhookSecret,
            ObjectMapper objectMapper,
            HttpClient httpClient) {
        this.apiBaseUrl = apiBaseUrl != null ? apiBaseUrl.replaceAll("/+$", "") : "https://api.bitbucket.org/2.0";
        this.accessToken = accessToken != null ? accessToken.trim() : "";
        this.webhookSecret = webhookSecret != null ? webhookSecret.trim() : "";
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    @Override
    public ScmProviderType providerType() {
        return ScmProviderType.BITBUCKET;
    }

    @Override
    public boolean isConfigured() {
        return !accessToken.isBlank();
    }

    @Override
    public boolean verifyWebhookSignature(byte[] payloadBytes, String signatureHeader) {
        if (webhookSecret.isBlank() || signatureHeader == null || signatureHeader.isBlank() || payloadBytes == null) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = "sha256=" + HexFormat.of().formatHex(mac.doFinal(payloadBytes));
            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    signatureHeader.trim().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public Optional<String> fetchFileContent(Repository repository, String ref, String filePath) {
        if (!isConfigured() || repository == null || repository.getFullName() == null) {
            return Optional.empty();
        }
        try {
            String branchRef = (ref != null && !ref.isBlank()) ? ref : repository.getDefaultBranch();
            String url = apiBaseUrl + "/repositories/" + repository.getFullName() + "/src/" + branchRef + "/" + filePath;
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Authorization", "Bearer " + accessToken)
                    .GET()
                    .timeout(Duration.ofSeconds(15))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() == 200 ? Optional.ofNullable(resp.body()) : Optional.empty();
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<String> fetchBranchProtectionJson(Repository repository, String branch) {
        if (!isConfigured() || repository == null || repository.getFullName() == null) {
            return Optional.empty();
        }
        try {
            String url = apiBaseUrl + "/repositories/" + repository.getFullName() + "/branch-restrictions";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Authorization", "Bearer " + accessToken)
                    .GET()
                    .timeout(Duration.ofSeconds(15))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() == 200 ? Optional.ofNullable(resp.body()) : Optional.empty();
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    @Override
    public CheckRunPublishOutcome publishCheckRun(
            Repository repository,
            int pullRequestNumber,
            CheckRunPublishCommand command) {
        if (!isConfigured()) {
            return new CheckRunPublishOutcome(
                    false, false, null, command.conclusion(),
                    "Bitbucket integration token is not configured; check run persisted locally.");
        }
        try {
            String state = "success".equalsIgnoreCase(command.conclusion())
                    ? "SUCCESSFUL"
                    : ("failure".equalsIgnoreCase(command.conclusion()) ? "FAILED" : "INPROGRESS");
            String bodyJson = objectMapper.writeValueAsString(Map.of(
                    "state", state,
                    "key", "forgeai-merge-readiness",
                    "name", command.checkName() != null ? command.checkName() : "ForgeAI Merge Readiness",
                    "description", command.title() != null ? command.title() : "ForgeAI Evaluation"
            ));
            String url = apiBaseUrl + "/repositories/" + repository.getFullName()
                    + "/commit/" + command.headSha() + "/statuses/build";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Authorization", "Bearer " + accessToken)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8))
                    .timeout(Duration.ofSeconds(15))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                JsonNode node = objectMapper.readTree(resp.body());
                return new CheckRunPublishOutcome(true, true, node.path("uuid").asText(null), command.conclusion(), "Published to Bitbucket Build Status API");
            }
            return new CheckRunPublishOutcome(true, false, null, command.conclusion(), "Bitbucket API HTTP " + resp.statusCode());
        } catch (Exception e) {
            return new CheckRunPublishOutcome(true, false, null, command.conclusion(), "Bitbucket publish failed: " + e.getMessage());
        }
    }
}
