package com.forgeai.testing.application.service;

import com.forgeai.testing.application.command.CreateTestCaseCommand;
import com.forgeai.testing.application.command.CreateTestSuiteCommand;
import com.forgeai.testing.application.command.UpdateTestCaseCommand;
import com.forgeai.testing.application.command.UpdateTestSuiteCommand;
import com.forgeai.testing.domain.exception.DuplicateResourceException;
import com.forgeai.testing.domain.exception.ResourceNotFoundException;
import com.forgeai.testing.domain.model.TestCase;
import com.forgeai.testing.domain.model.TestExecutionType;
import com.forgeai.testing.domain.model.TestPriority;
import com.forgeai.testing.domain.model.TestSuite;
import com.forgeai.testing.domain.repository.TestCaseRepository;
import com.forgeai.testing.domain.repository.TestSuiteRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TestAuthoringService {

    private final TestSuiteRepository testSuiteRepository;
    private final TestCaseRepository testCaseRepository;
    private final TenantScopeHelper tenantScopeHelper;
    private final AuditService auditService;

    @Transactional
    public TestSuite createSuite(UUID workspaceId, UUID organizationId, String scope, CreateTestSuiteCommand command) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        String name = command.name().trim();

        testSuiteRepository.findByWorkspaceIdAndRepositoryIdAndName(
                        tenant.effectiveWorkspaceId(), command.repositoryId(), name)
                .ifPresent(existing -> {
                    throw new DuplicateResourceException("A test suite with this name already exists for the repository.");
                });

        Instant now = Instant.now();
        TestSuite suite = TestSuite.builder()
                .workspaceId(tenant.effectiveWorkspaceId())
                .organizationId(tenant.organizationId())
                .scope(tenant.scope())
                .repositoryId(command.repositoryId())
                .name(name)
                .framework(normalizeFramework(command.framework(), "JUNIT"))
                .description(command.description())
                .tags(command.tags() != null ? command.tags() : List.of())
                .priority(normalizePriority(command.priority(), "MEDIUM"))
                .executionType(normalizeExecutionType(command.executionType(), "AUTOMATED"))
                .version(1)
                .createdAt(now)
                .updatedAt(now)
                .build();

        TestSuite saved = testSuiteRepository.save(suite);
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.suite.created",
                "TEST_SUITE",
                saved.getId().toString(),
                "CREATE_SUITE",
                "SUCCESS",
                Map.of("name", saved.getName(), "executionType", saved.getExecutionType())
        );
        return saved;
    }

    @Transactional(readOnly = true)
    public List<TestSuite> listSuites(UUID workspaceId, UUID organizationId, String scope,
                                      UUID repositoryId, String executionType, String query) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        List<TestSuite> base = repositoryId != null
                ? testSuiteRepository.findAllActiveByWorkspaceIdAndRepositoryId(tenant.effectiveWorkspaceId(), repositoryId)
                : testSuiteRepository.findAllActiveByWorkspaceId(tenant.effectiveWorkspaceId());

        String normalizedExecType = executionType != null && !executionType.isBlank()
                ? executionType.trim().toUpperCase(Locale.ROOT)
                : null;
        String lowerQuery = query != null && !query.isBlank() ? query.trim().toLowerCase(Locale.ROOT) : null;

        return base.stream()
                .filter(s -> normalizedExecType == null || normalizedExecType.equalsIgnoreCase(s.getExecutionType()))
                .filter(s -> lowerQuery == null
                        || (s.getName() != null && s.getName().toLowerCase(Locale.ROOT).contains(lowerQuery))
                        || (s.getDescription() != null && s.getDescription().toLowerCase(Locale.ROOT).contains(lowerQuery)))
                .toList();
    }

    @Transactional(readOnly = true)
    public TestSuite getSuite(UUID workspaceId, UUID organizationId, String scope, UUID suiteId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        return testSuiteRepository.findActiveByIdAndWorkspaceId(suiteId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test suite not found: " + suiteId));
    }

    @Transactional
    public TestSuite updateSuite(UUID workspaceId, UUID organizationId, String scope,
                                 UUID suiteId, UpdateTestSuiteCommand command) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestSuite existing = testSuiteRepository.findActiveByIdAndWorkspaceId(suiteId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test suite not found: " + suiteId));

        if (command.version() != null && !Objects.equals(command.version(), existing.getVersion())) {
            throw new OptimisticLockingFailureException("Test suite version mismatch; please refresh and retry.");
        }

        if (command.name() != null && !command.name().isBlank()) {
            String trimmedName = command.name().trim();
            if (!trimmedName.equals(existing.getName())) {
                testSuiteRepository.findByWorkspaceIdAndRepositoryIdAndName(
                                tenant.effectiveWorkspaceId(), existing.getRepositoryId(), trimmedName)
                        .filter(conflict -> !conflict.getId().equals(suiteId))
                        .ifPresent(conflict -> {
                            throw new DuplicateResourceException("A test suite with this name already exists for the repository.");
                        });
                existing.setName(trimmedName);
            }
        }
        if (command.framework() != null && !command.framework().isBlank()) {
            existing.setFramework(normalizeFramework(command.framework(), existing.getFramework()));
        }
        if (command.description() != null) {
            existing.setDescription(command.description());
        }
        if (command.tags() != null) {
            existing.setTags(command.tags());
        }
        if (command.priority() != null && !command.priority().isBlank()) {
            existing.setPriority(normalizePriority(command.priority(), existing.getPriority()));
        }
        if (command.executionType() != null && !command.executionType().isBlank()) {
            existing.setExecutionType(normalizeExecutionType(command.executionType(), existing.getExecutionType()));
        }

        TestSuite updated = testSuiteRepository.save(existing);
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.suite.updated",
                "TEST_SUITE",
                updated.getId().toString(),
                "UPDATE_SUITE",
                "SUCCESS",
                Map.of("name", updated.getName(), "version", updated.getVersion())
        );
        return updated;
    }

    @Transactional
    public void deleteSuite(UUID workspaceId, UUID organizationId, String scope, UUID suiteId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestSuite existing = testSuiteRepository.findActiveByIdAndWorkspaceId(suiteId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test suite not found: " + suiteId));

        Instant now = Instant.now();
        existing.setDeletedAt(now);
        testSuiteRepository.save(existing);

        List<TestCase> suiteCases = testCaseRepository.findAllActiveBySuiteIdAndWorkspaceId(
                suiteId, tenant.effectiveWorkspaceId());
        for (TestCase tc : suiteCases) {
            tc.setDeletedAt(now);
            testCaseRepository.save(tc);
        }

        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.suite.deleted",
                "TEST_SUITE",
                suiteId.toString(),
                "SOFT_DELETE_SUITE",
                "SUCCESS",
                Map.of("cascadedCases", suiteCases.size())
        );
    }

    @Transactional
    public TestCase createCase(UUID workspaceId, UUID organizationId, String scope, CreateTestCaseCommand command) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestSuite suite = testSuiteRepository.findActiveByIdAndWorkspaceId(command.suiteId(), tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test suite not found: " + command.suiteId()));

        String name = command.name().trim();
        String classname = command.classname() != null && !command.classname().isBlank()
                ? command.classname().trim()
                : null;

        testCaseRepository.findBySuiteIdAndNameAndClassname(suite.getId(), name, classname)
                .ifPresent(existing -> {
                    throw new DuplicateResourceException("A test case with this name and class already exists in the suite.");
                });

        Instant now = Instant.now();
        TestCase testCase = TestCase.builder()
                .workspaceId(tenant.effectiveWorkspaceId())
                .organizationId(tenant.organizationId())
                .scope(tenant.scope())
                .suiteId(suite.getId())
                .name(name)
                .classname(classname)
                .requirementKey(normalizeRequirementKey(command.requirementKey()))
                .description(command.description())
                .tags(command.tags() != null ? command.tags() : List.of())
                .priority(normalizePriority(command.priority(), "MEDIUM"))
                .executionType(normalizeExecutionType(command.executionType(), suite.getExecutionType()))
                .steps(command.steps() != null ? command.steps() : List.of())
                .expectedResult(command.expectedResult())
                .version(1)
                .createdAt(now)
                .updatedAt(now)
                .build();

        TestCase saved = testCaseRepository.save(testCase);
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.case.created",
                "TEST_CASE",
                saved.getId().toString(),
                "CREATE_CASE",
                "SUCCESS",
                Map.of("name", saved.getName(), "suiteId", suite.getId().toString())
        );
        return saved;
    }

    @Transactional(readOnly = true)
    public List<TestCase> listCases(UUID workspaceId, UUID organizationId, String scope,
                                    UUID suiteId, String requirementKey, String priority,
                                    String executionType, String query) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        List<TestCase> base;
        if (suiteId != null) {
            base = testCaseRepository.findAllActiveBySuiteIdAndWorkspaceId(suiteId, tenant.effectiveWorkspaceId());
        } else if (requirementKey != null && !requirementKey.isBlank()) {
            base = testCaseRepository.findAllByWorkspaceIdAndRequirementKey(
                    tenant.effectiveWorkspaceId(), requirementKey.trim().toUpperCase(Locale.ROOT));
        } else {
            base = testCaseRepository.findAllActiveByWorkspaceId(tenant.effectiveWorkspaceId());
        }

        String normPriority = priority != null && !priority.isBlank() ? priority.trim().toUpperCase(Locale.ROOT) : null;
        String normExecType = executionType != null && !executionType.isBlank() ? executionType.trim().toUpperCase(Locale.ROOT) : null;
        String normReq = requirementKey != null && !requirementKey.isBlank() ? requirementKey.trim().toUpperCase(Locale.ROOT) : null;
        String lowerQuery = query != null && !query.isBlank() ? query.trim().toLowerCase(Locale.ROOT) : null;

        return base.stream()
                .filter(c -> normReq == null || normReq.equalsIgnoreCase(c.getRequirementKey()))
                .filter(c -> normPriority == null || normPriority.equalsIgnoreCase(c.getPriority()))
                .filter(c -> normExecType == null || normExecType.equalsIgnoreCase(c.getExecutionType()))
                .filter(c -> lowerQuery == null
                        || (c.getName() != null && c.getName().toLowerCase(Locale.ROOT).contains(lowerQuery))
                        || (c.getClassname() != null && c.getClassname().toLowerCase(Locale.ROOT).contains(lowerQuery))
                        || (c.getDescription() != null && c.getDescription().toLowerCase(Locale.ROOT).contains(lowerQuery)))
                .toList();
    }

    @Transactional(readOnly = true)
    public TestCase getCase(UUID workspaceId, UUID organizationId, String scope, UUID caseId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        return testCaseRepository.findActiveByIdAndWorkspaceId(caseId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test case not found: " + caseId));
    }

    @Transactional
    public TestCase updateCase(UUID workspaceId, UUID organizationId, String scope,
                               UUID caseId, UpdateTestCaseCommand command) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestCase existing = testCaseRepository.findActiveByIdAndWorkspaceId(caseId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test case not found: " + caseId));

        if (command.version() != null && !Objects.equals(command.version(), existing.getVersion())) {
            throw new OptimisticLockingFailureException("Test case version mismatch; please refresh and retry.");
        }

        if (command.name() != null && !command.name().isBlank()) {
            existing.setName(command.name().trim());
        }
        if (command.classname() != null) {
            existing.setClassname(command.classname().isBlank() ? null : command.classname().trim());
        }
        if (command.requirementKey() != null) {
            existing.setRequirementKey(normalizeRequirementKey(command.requirementKey()));
        }
        if (command.description() != null) {
            existing.setDescription(command.description());
        }
        if (command.tags() != null) {
            existing.setTags(command.tags());
        }
        if (command.priority() != null && !command.priority().isBlank()) {
            existing.setPriority(normalizePriority(command.priority(), existing.getPriority()));
        }
        if (command.executionType() != null && !command.executionType().isBlank()) {
            existing.setExecutionType(normalizeExecutionType(command.executionType(), existing.getExecutionType()));
        }
        if (command.steps() != null) {
            existing.setSteps(command.steps());
        }
        if (command.expectedResult() != null) {
            existing.setExpectedResult(command.expectedResult());
        }

        TestCase updated = testCaseRepository.save(existing);
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.case.updated",
                "TEST_CASE",
                updated.getId().toString(),
                "UPDATE_CASE",
                "SUCCESS",
                Map.of("name", updated.getName(), "version", updated.getVersion())
        );
        return updated;
    }

    @Transactional
    public void deleteCase(UUID workspaceId, UUID organizationId, String scope, UUID caseId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestCase existing = testCaseRepository.findActiveByIdAndWorkspaceId(caseId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test case not found: " + caseId));

        existing.setDeletedAt(Instant.now());
        testCaseRepository.save(existing);
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.case.deleted",
                "TEST_CASE",
                caseId.toString(),
                "SOFT_DELETE_CASE",
                "SUCCESS",
                Map.of("name", existing.getName())
        );
    }

    private String normalizePriority(String priority, String fallback) {
        if (priority == null || priority.isBlank()) return fallback != null ? fallback : "MEDIUM";
        try {
            return TestPriority.valueOf(priority.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid priority: " + priority);
        }
    }

    private String normalizeExecutionType(String executionType, String fallback) {
        if (executionType == null || executionType.isBlank()) return fallback != null ? fallback : "AUTOMATED";
        try {
            return TestExecutionType.valueOf(executionType.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid executionType: " + executionType);
        }
    }

    private String normalizeFramework(String framework, String fallback) {
        return (framework != null && !framework.isBlank()) ? framework.trim().toUpperCase(Locale.ROOT) : fallback;
    }

    private String normalizeRequirementKey(String requirementKey) {
        return (requirementKey != null && !requirementKey.isBlank())
                ? requirementKey.trim().toUpperCase(Locale.ROOT)
                : null;
    }
}
