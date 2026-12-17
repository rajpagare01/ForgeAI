package com.forgeai.sourcecontrol.infrastructure.scm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.port.ScmProviderPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Component
public class GitLabScmProviderAdapter implements ScmProviderPort {

    private final String apiBaseUrl;
    private final String accessToken;
    private final String webhookToken;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Autowired
    public GitLabScmProviderAdapter(
            @Value("${forgeai.gitlab.api-url:https://gitlab.com/api/v4}") String apiBaseUrl,
            @Value("${forgeai.gitlab.token:}") String accessToken,
            @Value("${forgeai.gitlab.webhook-token:}") String webhookToken,
            ObjectMapper objectMapper) {
        this(apiBaseUrl, accessToken, webhookToken, objectMapper,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
    }

    public GitLabScmProviderAdapter(
            String apiBaseUrl,
            String accessToken,
            String webhookToken,
            ObjectMapper objectMapper,
            HttpClient httpClient) {
        this.apiBaseUrl = apiBaseUrl != null ? apiBaseUrl.replaceAll("/+$", "") : "https://gitlab.com/api/v4";
        this.accessToken = accessToken != null ? accessToken.trim() : "";
        this.webhookToken = webhookToken != null ? webhookToken.trim() : "";
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    @Override
    public ScmProviderType providerType() {
        return ScmProviderType.GITLAB;
    }

    @Override
    public boolean isConfigured() {
        return !accessToken.isBlank();
    }

    @Override
    public boolean verifyWebhookSignature(byte[] payloadBytes, String signatureOrTokenHeader) {
        if (webhookToken.isBlank() || signatureOrTokenHeader == null || signatureOrTokenHeader.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                webhookToken.getBytes(StandardCharsets.UTF_8),
                signatureOrTokenHeader.trim().getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Optional<String> fetchFileContent(Repository repository, String ref, String filePath) {
        if (!isConfigured() || repository == null || repository.getFullName() == null) {
            return Optional.empty();
        }
        try {
            String encodedProject = URLEncoder.encode(repository.getFullName(), StandardCharsets.UTF_8);
            String encodedFile = URLEncoder.encode(filePath, StandardCharsets.UTF_8);
            String branchRef = (ref != null && !ref.isBlank()) ? ref : repository.getDefaultBranch();
            String url = apiBaseUrl + "/projects/" + encodedProject + "/repository/files/" + encodedFile
                    + "/raw?ref=" + URLEncoder.encode(branchRef, StandardCharsets.UTF_8);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("PRIVATE-TOKEN", accessToken)
                    .GET()
                    .timeout(Duration.ofSeconds(15))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() == 200 ? Optional.ofNullable(resp.body()) : Optional.empty();
        } catch (Exception e) {
            log.debug("GitLab fetchFileContent failed for {}: {}", repository.getFullName(), e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<String> fetchBranchProtectionJson(Repository repository, String branch) {
        if (!isConfigured() || repository == null || repository.getFullName() == null) {
            return Optional.empty();
        }
        try {
            String encodedProject = URLEncoder.encode(repository.getFullName(), StandardCharsets.UTF_8);
            String targetBranch = (branch != null && !branch.isBlank()) ? branch : repository.getDefaultBranch();
            String url = apiBaseUrl + "/projects/" + encodedProject + "/protected_branches/"
                    + URLEncoder.encode(targetBranch, StandardCharsets.UTF_8);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("PRIVATE-TOKEN", accessToken)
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
                    "GitLab integration token is not configured; check run persisted locally.");
        }
        try {
            String encodedProject = URLEncoder.encode(repository.getFullName(), StandardCharsets.UTF_8);
            String state = switch (command.conclusion() != null ? command.conclusion().toLowerCase() : "") {
                case "success" -> "success";
                case "failure", "action_required" -> "failed";
                case "neutral", "skipped" -> "canceled";
                default -> "running";
            };
            String bodyJson = objectMapper.writeValueAsString(Map.of(
                    "state", state,
                    "name", command.checkName() != null ? command.checkName() : "ForgeAI Merge Readiness",
                    "description", command.title() != null ? command.title() : "ForgeAI Check"
            ));
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(apiBaseUrl + "/projects/" + encodedProject + "/statuses/" + command.headSha()))
                    .header("PRIVATE-TOKEN", accessToken)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8))
                    .timeout(Duration.ofSeconds(15))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                JsonNode node = objectMapper.readTree(resp.body());
                return new CheckRunPublishOutcome(true, true, node.path("id").asText(null), command.conclusion(), "Published to GitLab Commit Status API");
            }
            return new CheckRunPublishOutcome(true, false, null, command.conclusion(), "GitLab API HTTP " + resp.statusCode());
        } catch (Exception e) {
            return new CheckRunPublishOutcome(true, false, null, command.conclusion(), "GitLab publish failed: " + e.getMessage());
        }
    }
}
