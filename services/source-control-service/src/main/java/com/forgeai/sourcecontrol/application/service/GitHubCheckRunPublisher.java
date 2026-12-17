package com.forgeai.sourcecontrol.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.sourcecontrol.domain.exception.ResourceNotFoundException;
import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.port.ScmProviderPort;
import com.forgeai.sourcecontrol.domain.repository.RepositoryRepository;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppNotConfiguredException;
import com.forgeai.sourcecontrol.infrastructure.persistence.entity.PrCheckRunJpaEntity;
import com.forgeai.sourcecontrol.infrastructure.persistence.repository.SpringDataPrCheckRunRepository;
import com.forgeai.sourcecontrol.infrastructure.scm.ScmProviderRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class GitHubCheckRunPublisher {

    private final RepositoryApplicationService repositoryApplicationService;
    private final RepositoryRepository repositoryRepository;
    private final SpringDataPrCheckRunRepository checkRunRepository;
    private final ScmProviderRegistry scmProviderRegistry;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private AuditService auditService;

    public record CheckRunPublishView(
            UUID id,
            UUID repositoryId,
            int pullRequestNumber,
            String headSha,
            String status,
            String conclusion,
            String summary,
            String externalCheckId,
            boolean providerConfigured,
            boolean publishedRemote,
            String message,
            List<ScmProviderPort.CheckRunAnnotation> annotations,
            Instant syncedAt
    ) {}

    @Transactional
    public CheckRunPublishView publishForTenant(
            UUID organizationId,
            UUID workspaceId,
            UUID callerUserId,
            UUID repoId,
            int prNumber,
            ScmProviderPort.CheckRunPublishCommand command,
            boolean strictRemote) {
        Repository repo = repositoryApplicationService.getRepository(organizationId, workspaceId, repoId, callerUserId);
        return publishInternal(repo, prNumber, command, strictRemote);
    }

    @Transactional
    public CheckRunPublishView publishFromInternal(
            UUID repoId,
            int prNumber,
            ScmProviderPort.CheckRunPublishCommand command) {
        Repository repo = repositoryRepository.findById(repoId)
                .orElseThrow(() -> new ResourceNotFoundException("Repository not found: " + repoId));
        return publishInternal(repo, prNumber, command, false);
    }

    @Transactional(readOnly = true)
    public List<CheckRunPublishView> listCheckRuns(
            UUID organizationId,
            UUID workspaceId,
            UUID callerUserId,
            UUID repoId,
            int prNumber) {
        repositoryApplicationService.getRepository(organizationId, workspaceId, repoId, callerUserId);
        return checkRunRepository.findByRepositoryIdAndPullRequestNumberOrderBySyncedAtDesc(repoId, prNumber)
                .stream()
                .map(e -> new CheckRunPublishView(
                        e.getId(),
                        e.getRepositoryId(),
                        e.getPullRequestNumber(),
                        e.getHeadSha(),
                        e.getStatus(),
                        e.getConclusion(),
                        e.getSummary(),
                        e.getExternalCheckId(),
                        true,
                        e.getExternalCheckId() != null && !e.getExternalCheckId().isBlank(),
                        "Synced",
                        readAnnotations(e.getAnnotationsJson()),
                        e.getSyncedAt()
                ))
                .toList();
    }

    private CheckRunPublishView publishInternal(
            Repository repo,
            int prNumber,
            ScmProviderPort.CheckRunPublishCommand command,
            boolean strictRemote) {
        String normalizedStatus = normalizeStatus(command.status());
        String normalizedConclusion = normalizeConclusion(command.conclusion());
        String sha = (command.headSha() != null && !command.headSha().isBlank())
                ? command.headSha().trim()
                : (repo.getLatestObservedSha() != null ? repo.getLatestObservedSha() : "0000000");

        ScmProviderPort.CheckRunPublishCommand effectiveCmd = new ScmProviderPort.CheckRunPublishCommand(
                command.checkName(),
                sha,
                normalizedStatus,
                normalizedConclusion,
                command.title(),
                command.summary(),
                command.annotations() != null ? command.annotations() : List.of(),
                command.postSummaryComment()
        );

        ScmProviderPort provider = scmProviderRegistry.resolve(repo);
        ScmProviderPort.CheckRunPublishOutcome outcome;
        if (provider == null) {
            outcome = new ScmProviderPort.CheckRunPublishOutcome(
                    false, false, null, normalizedConclusion, "No SCM adapter registered");
        } else {
            outcome = provider.publishCheckRun(repo, prNumber, effectiveCmd);
        }

        if (strictRemote && !outcome.providerConfigured()) {
            throw new GitHubAppNotConfiguredException(outcome.message());
        }

        PrCheckRunJpaEntity entity = PrCheckRunJpaEntity.builder()
                .workspaceId(repo.getWorkspaceId())
                .organizationId(repo.getOrganizationId())
                .repositoryId(repo.getId())
                .pullRequestNumber(prNumber)
                .headSha(sha)
                .externalCheckId(outcome.externalCheckId())
                .status(normalizedStatus.toUpperCase(Locale.ROOT))
                .conclusion(normalizedConclusion)
                .summary(effectiveCmd.summary())
                .annotationsJson(writeAnnotations(effectiveCmd.annotations()))
                .syncedAt(Instant.now())
                .build();

        PrCheckRunJpaEntity saved = checkRunRepository.save(entity);

        if (auditService != null && (repo.getOrganizationId() != null || repo.getWorkspaceId() != null)) {
            auditService.recordEvent(
                    repo.getOrganizationId(),
                    repo.getWorkspaceId(),
                    null,
                    "PR_CHECK_RUN_PUBLISHED",
                    "PULL_REQUEST",
                    repo.getId() + "#" + prNumber,
                    "PUBLISH_CHECK_RUN",
                    outcome.publishedRemote() ? "SUCCESS" : "LOCAL_ONLY",
                    Map.of("conclusion", normalizedConclusion != null ? normalizedConclusion : "neutral",
                           "providerConfigured", outcome.providerConfigured())
            );
        }

        return new CheckRunPublishView(
                saved.getId(),
                saved.getRepositoryId(),
                saved.getPullRequestNumber(),
                saved.getHeadSha(),
                saved.getStatus(),
                saved.getConclusion(),
                saved.getSummary(),
                saved.getExternalCheckId(),
                outcome.providerConfigured(),
                outcome.publishedRemote(),
                outcome.message(),
                effectiveCmd.annotations(),
                saved.getSyncedAt()
        );
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) return "COMPLETED";
        String up = status.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("QUEUED", "IN_PROGRESS", "COMPLETED").contains(up)) {
            return "COMPLETED";
        }
        return up;
    }

    private String normalizeConclusion(String conclusion) {
        if (conclusion == null || conclusion.isBlank()) return "neutral";
        String low = conclusion.trim().toLowerCase(Locale.ROOT);
        if (!Set.of("success", "failure", "neutral", "action_required", "skipped").contains(low)) {
            return "neutral";
        }
        return low;
    }

    private String writeAnnotations(List<ScmProviderPort.CheckRunAnnotation> annotations) {
        try {
            return objectMapper.writeValueAsString(annotations != null ? annotations : List.of());
        } catch (Exception e) {
            return "[]";
        }
    }

    private List<ScmProviderPort.CheckRunAnnotation> readAnnotations(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private static final class Set {
        static java.util.Set<String> of(String... values) {
            return java.util.Set.of(values);
        }
    }
}
