package com.forgeai.sourcecontrol.infrastructure.scm;

import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.port.ScmProviderPort;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppClient;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppConfig;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubSignatureVerifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;

@Slf4j
@Component
@RequiredArgsConstructor
public class GitHubScmProviderAdapter implements ScmProviderPort {

    private final GitHubAppConfig gitHubAppConfig;
    private final GitHubAppClient gitHubAppClient;
    private final GitHubSignatureVerifier signatureVerifier;

    @Override
    public ScmProviderType providerType() {
        return ScmProviderType.GITHUB;
    }

    @Override
    public boolean isConfigured() {
        return gitHubAppConfig != null && gitHubAppConfig.isConfigured();
    }

    @Override
    public boolean verifyWebhookSignature(byte[] payloadBytes, String signatureHeader) {
        return signatureVerifier.isValid(payloadBytes, signatureHeader);
    }

    @Override
    public Optional<String> fetchFileContent(Repository repository, String ref, String filePath) {
        if (!isConfigured() || repository == null) {
            return Optional.empty();
        }
        return gitHubAppClient.fetchRawFileContent(
                repository.getInstallationId(), repository.getFullName(), ref, filePath);
    }

    @Override
    public Optional<String> fetchBranchProtectionJson(Repository repository, String branch) {
        if (!isConfigured() || repository == null) {
            return Optional.empty();
        }
        String effectiveBranch = (branch != null && !branch.isBlank())
                ? branch
                : (repository.getDefaultBranch() != null ? repository.getDefaultBranch() : "main");
        return gitHubAppClient.fetchBranchProtectionJson(
                repository.getInstallationId(), repository.getFullName(), effectiveBranch);
    }

    @Override
    public CheckRunPublishOutcome publishCheckRun(
            Repository repository,
            int pullRequestNumber,
            CheckRunPublishCommand command) {
        if (!isConfigured()) {
            return new CheckRunPublishOutcome(
                    false,
                    false,
                    null,
                    command.conclusion(),
                    "GitHub App credentials are not configured; check run saved locally."
            );
        }

        Map<String, Object> payload = buildGitHubCheckRunPayload(command);
        Optional<String> checkIdOpt = gitHubAppClient.createCheckRun(
                repository.getInstallationId(),
                repository.getFullName(),
                payload
        );

        if (command.postSummaryComment() && pullRequestNumber > 0 && command.summary() != null && !command.summary().isBlank()) {
            String commentBody = "## " + (command.title() != null ? command.title() : "ForgeAI Merge Readiness")
                    + "\n\n**Verdict:** `" + command.conclusion() + "`\n\n" + command.summary();
            gitHubAppClient.postPullRequestComment(
                    repository.getInstallationId(),
                    repository.getFullName(),
                    pullRequestNumber,
                    commentBody);
        }

        return checkIdOpt
                .map(id -> new CheckRunPublishOutcome(true, true, id, command.conclusion(), "Published to GitHub Checks API"))
                .orElseGet(() -> new CheckRunPublishOutcome(true, false, null, command.conclusion(), "GitHub Checks API did not return a check_run id"));
    }

    public Map<String, Object> buildGitHubCheckRunPayload(CheckRunPublishCommand command) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("name", command.checkName() != null && !command.checkName().isBlank()
                ? command.checkName()
                : "ForgeAI Merge Readiness");
        payload.put("head_sha", command.headSha());
        payload.put("status", command.status() != null && !command.status().isBlank()
                ? command.status().toLowerCase(Locale.ROOT)
                : "completed");

        if ("completed".equalsIgnoreCase(String.valueOf(payload.get("status"))) && command.conclusion() != null) {
            payload.put("conclusion", command.conclusion().toLowerCase(Locale.ROOT));
        }

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("title", command.title() != null && !command.title().isBlank()
                ? command.title()
                : "ForgeAI Merge Readiness Evaluation");
        output.put("summary", command.summary() != null ? command.summary() : "");

        List<Map<String, Object>> ghAnnotations = new ArrayList<>();
        if (command.annotations() != null) {
            for (CheckRunAnnotation a : command.annotations().stream().limit(50).toList()) {
                if (a.path() == null || a.path().isBlank() || a.message() == null || a.message().isBlank()) {
                    continue;
                }
                Map<String, Object> ann = new LinkedHashMap<>();
                ann.put("path", a.path());
                int start = Math.max(1, a.startLine());
                int end = Math.max(start, a.endLine());
                ann.put("start_line", start);
                ann.put("end_line", end);
                ann.put("annotation_level", normalizeAnnotationLevel(a.annotationLevel()));
                ann.put("message", a.message());
                if (a.title() != null && !a.title().isBlank()) {
                    ann.put("title", a.title());
                }
                ghAnnotations.add(ann);
            }
        }
        output.put("annotations", ghAnnotations);
        payload.put("output", output);
        return payload;
    }

    private String normalizeAnnotationLevel(String level) {
        if (level == null) return "warning";
        return switch (level.trim().toLowerCase(Locale.ROOT)) {
            case "failure", "critical", "high", "error" -> "failure";
            case "notice", "low", "info" -> "notice";
            default -> "warning";
        };
    }
}
