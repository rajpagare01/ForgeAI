package com.forgeai.sourcecontrol.domain.port;

import com.forgeai.sourcecontrol.domain.model.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Multi-SCM abstraction port implemented by GitHub, GitLab, and Bitbucket provider adapters.
 */
public interface ScmProviderPort {

    enum ScmProviderType {
        GITHUB,
        GITLAB,
        BITBUCKET
    }

    record CheckRunAnnotation(
            String path,
            int startLine,
            int endLine,
            String annotationLevel,
            String message,
            String title
    ) {}

    record CheckRunPublishCommand(
            String checkName,
            String headSha,
            String status,
            String conclusion,
            String title,
            String summary,
            List<CheckRunAnnotation> annotations,
            boolean postSummaryComment
    ) {}

    record CheckRunPublishOutcome(
            boolean providerConfigured,
            boolean publishedRemote,
            String externalCheckId,
            String conclusion,
            String message
    ) {}

    ScmProviderType providerType();

    boolean isConfigured();

    boolean verifyWebhookSignature(byte[] payloadBytes, String signatureOrTokenHeader);

    Optional<String> fetchFileContent(Repository repository, String ref, String filePath);

    Optional<String> fetchBranchProtectionJson(Repository repository, String branch);

    CheckRunPublishOutcome publishCheckRun(Repository repository, int pullRequestNumber, CheckRunPublishCommand command);
}
