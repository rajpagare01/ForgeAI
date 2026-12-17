package com.forgeai.sourcecontrol.application.service;

import com.forgeai.sourcecontrol.domain.exception.ResourceNotFoundException;
import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.port.ScmProviderPort;
import com.forgeai.sourcecontrol.domain.repository.RepositoryRepository;
import com.forgeai.sourcecontrol.infrastructure.persistence.entity.RepositoryGovernanceRuleJpaEntity;
import com.forgeai.sourcecontrol.infrastructure.persistence.repository.SpringDataRepositoryGovernanceRuleRepository;
import com.forgeai.sourcecontrol.infrastructure.scm.ScmProviderRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RepositoryGovernanceService {

    private final RepositoryApplicationService repositoryApplicationService;
    private final RepositoryRepository repositoryRepository;
    private final SpringDataRepositoryGovernanceRuleRepository governanceRepository;
    private final ScmProviderRegistry scmProviderRegistry;

    public record RepositoryGovernanceView(
            UUID repositoryId,
            String provider,
            boolean hasCodeowners,
            int codeownersRulesCount,
            List<String> codeownersPreview,
            String codeownersContent,
            String branchProtectionJson,
            Instant syncedAt
    ) {}

    @Transactional(readOnly = true)
    public RepositoryGovernanceView getGovernance(
            UUID organizationId,
            UUID workspaceId,
            UUID callerUserId,
            UUID repoId) {
        Repository repo = repositoryApplicationService.getRepository(organizationId, workspaceId, repoId, callerUserId);
        return buildView(repo, governanceRepository.findById(repoId).orElse(null));
    }

    @Transactional(readOnly = true)
    public RepositoryGovernanceView getGovernanceInternal(UUID repoId) {
        Repository repo = repositoryRepository.findById(repoId)
                .orElseThrow(() -> new ResourceNotFoundException("Repository not found: " + repoId));
        return buildView(repo, governanceRepository.findById(repoId).orElse(null));
    }

    @Transactional
    public RepositoryGovernanceView saveGovernance(
            UUID organizationId,
            UUID workspaceId,
            UUID callerUserId,
            UUID repoId,
            String codeownersContent,
            String branchProtectionJson) {
        Repository repo = repositoryApplicationService.getRepository(organizationId, workspaceId, repoId, callerUserId);
        RepositoryGovernanceRuleJpaEntity entity = governanceRepository.findById(repoId)
                .orElseGet(() -> RepositoryGovernanceRuleJpaEntity.builder().repositoryId(repoId).build());
        entity.setWorkspaceId(repo.getWorkspaceId());
        entity.setOrganizationId(repo.getOrganizationId());
        entity.setCodeownersContent(codeownersContent);
        entity.setBranchProtectionJson(branchProtectionJson);
        entity.setSyncedAt(Instant.now());
        RepositoryGovernanceRuleJpaEntity saved = governanceRepository.save(entity);
        return buildView(repo, saved);
    }

    @Transactional
    public RepositoryGovernanceView syncGovernanceForTenant(
            UUID organizationId,
            UUID workspaceId,
            UUID callerUserId,
            UUID repoId) {
        Repository repo = repositoryApplicationService.getRepository(organizationId, workspaceId, repoId, callerUserId);
        return syncFromScm(repo);
    }

    @Transactional
    public void syncGovernanceBestEffort(Repository repo) {
        if (repo == null || repo.getId() == null) {
            return;
        }
        try {
            syncFromScm(repo);
        } catch (Exception e) {
            log.debug("Governance sync best-effort skipped for repo {}: {}", repo.getId(), e.getMessage());
        }
    }

    private RepositoryGovernanceView syncFromScm(Repository repo) {
        ScmProviderPort provider = scmProviderRegistry.resolve(repo);
        String ref = repo.getDefaultBranch() != null ? repo.getDefaultBranch() : "main";
        Optional<String> existingCodeowners = Optional.empty();
        Optional<String> existingProtection = Optional.empty();

        if (provider != null && provider.isConfigured()) {
            for (String candidatePath : List.of(".github/CODEOWNERS", "CODEOWNERS", ".gitlab/CODEOWNERS", "docs/CODEOWNERS")) {
                existingCodeowners = provider.fetchFileContent(repo, ref, candidatePath);
                if (existingCodeowners.isPresent()) {
                    break;
                }
            }
            existingProtection = provider.fetchBranchProtectionJson(repo, ref);
        }

        RepositoryGovernanceRuleJpaEntity current = governanceRepository.findById(repo.getId())
                .orElseGet(() -> RepositoryGovernanceRuleJpaEntity.builder().repositoryId(repo.getId()).build());
        current.setWorkspaceId(repo.getWorkspaceId());
        current.setOrganizationId(repo.getOrganizationId());
        if (existingCodeowners.isPresent()) {
            current.setCodeownersContent(existingCodeowners.get());
        }
        if (existingProtection.isPresent()) {
            current.setBranchProtectionJson(existingProtection.get());
        }
        current.setSyncedAt(Instant.now());
        RepositoryGovernanceRuleJpaEntity saved = governanceRepository.save(current);
        return buildView(repo, saved);
    }

    private RepositoryGovernanceView buildView(Repository repo, RepositoryGovernanceRuleJpaEntity entity) {
        String codeowners = entity != null ? entity.getCodeownersContent() : null;
        String protection = entity != null ? entity.getBranchProtectionJson() : null;
        List<String> rules = (codeowners == null || codeowners.isBlank())
                ? List.of()
                : Arrays.stream(codeowners.split("\\r?\\n"))
                        .map(String::trim)
                        .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                        .toList();
        return new RepositoryGovernanceView(
                repo.getId(),
                repo.getProvider() != null ? repo.getProvider() : "GITHUB",
                !rules.isEmpty(),
                rules.size(),
                rules.stream().limit(25).toList(),
                codeowners,
                protection,
                entity != null ? entity.getSyncedAt() : null
        );
    }
}
