package com.forgeai.testing.infrastructure.persistence.mapper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.domain.model.*;
import com.forgeai.testing.infrastructure.persistence.entity.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

@Slf4j
@Component
public class TestingEntityDomainMapper {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<TestStep>> STEP_LIST_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public TestingEntityDomainMapper() {
        this(new ObjectMapper().findAndRegisterModules());
    }

    @Autowired
    public TestingEntityDomainMapper(@Autowired(required = false) ObjectMapper objectMapper) {
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper().findAndRegisterModules();
    }

    public List<String> readTags(String tagsJson) {
        if (tagsJson == null || tagsJson.isBlank()) {
            return Collections.emptyList();
        }
        try {
            return objectMapper.readValue(tagsJson, STRING_LIST_TYPE);
        } catch (JsonProcessingException e) {
            log.warn("Failed to deserialize test tags JSON (returning empty list): {}", e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    public String writeTags(List<String> tags) {
        if (tags == null) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(tags);
        } catch (JsonProcessingException e) {
            log.warn("Failed to serialize test tags to JSON (returning '[]'): {}", e.getMessage(), e);
            return "[]";
        }
    }

    public List<TestStep> readSteps(String stepsJson) {
        if (stepsJson == null || stepsJson.isBlank()) {
            return Collections.emptyList();
        }
        try {
            return objectMapper.readValue(stepsJson, STEP_LIST_TYPE);
        } catch (JsonProcessingException e) {
            log.warn("Failed to deserialize test steps JSON (returning empty list): {}", e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    public String writeSteps(List<TestStep> steps) {
        if (steps == null) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(steps);
        } catch (JsonProcessingException e) {
            log.warn("Failed to serialize test steps to JSON (returning '[]'): {}", e.getMessage(), e);
            return "[]";
        }
    }

    public TestSuite toDomain(TestSuiteJpaEntity entity) {
        if (entity == null)
            return null;
        return TestSuite.builder()
                .id(entity.getId())
                .organizationId(entity.getOrganizationId())
                .workspaceId(entity.getWorkspaceId())
                .scope(entity.getScope())
                .repositoryId(entity.getRepositoryId())
                .name(entity.getName())
                .framework(entity.getFramework())
                .description(entity.getDescription())
                .tags(readTags(entity.getTagsJson()))
                .priority(entity.getPriority())
                .executionType(entity.getExecutionType())
                .version(entity.getVersion())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .deletedAt(entity.getDeletedAt())
                .build();
    }

    public TestSuiteJpaEntity toEntity(TestSuite domain) {
        if (domain == null)
            return null;
        return TestSuiteJpaEntity.builder()
                .id(domain.getId())
                .organizationId(domain.getOrganizationId())
                .workspaceId(domain.getWorkspaceId())
                .scope(domain.getScope() != null ? domain.getScope() : "ORGANIZATION")
                .repositoryId(domain.getRepositoryId())
                .name(domain.getName())
                .framework(domain.getFramework() != null ? domain.getFramework() : "JUNIT")
                .description(domain.getDescription())
                .tagsJson(writeTags(domain.getTags()))
                .priority(domain.getPriority() != null ? domain.getPriority() : "MEDIUM")
                .executionType(domain.getExecutionType() != null ? domain.getExecutionType() : "AUTOMATED")
                .version(domain.getVersion() != null ? domain.getVersion() : 1)
                .createdAt(domain.getCreatedAt())
                .updatedAt(domain.getUpdatedAt())
                .deletedAt(domain.getDeletedAt())
                .build();
    }

    public TestCase toDomain(TestCaseJpaEntity entity) {
        if (entity == null)
            return null;
        return TestCase.builder()
                .id(entity.getId())
                .organizationId(entity.getOrganizationId())
                .workspaceId(entity.getWorkspaceId())
                .scope(entity.getScope())
                .suiteId(entity.getSuiteId())
                .name(entity.getName())
                .classname(entity.getClassname())
                .requirementKey(entity.getRequirementKey())
                .description(entity.getDescription())
                .tags(readTags(entity.getTagsJson()))
                .priority(entity.getPriority())
                .executionType(entity.getExecutionType())
                .steps(readSteps(entity.getStepsJson()))
                .expectedResult(entity.getExpectedResult())
                .version(entity.getVersion())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .deletedAt(entity.getDeletedAt())
                .build();
    }

    public TestCaseJpaEntity toEntity(TestCase domain) {
        if (domain == null)
            return null;
        return TestCaseJpaEntity.builder()
                .id(domain.getId())
                .organizationId(domain.getOrganizationId())
                .workspaceId(domain.getWorkspaceId())
                .scope(domain.getScope() != null ? domain.getScope() : "ORGANIZATION")
                .suiteId(domain.getSuiteId())
                .name(domain.getName())
                .classname(domain.getClassname())
                .requirementKey(domain.getRequirementKey())
                .description(domain.getDescription())
                .tagsJson(writeTags(domain.getTags()))
                .priority(domain.getPriority() != null ? domain.getPriority() : "MEDIUM")
                .executionType(domain.getExecutionType() != null ? domain.getExecutionType() : "AUTOMATED")
                .stepsJson(writeSteps(domain.getSteps()))
                .expectedResult(domain.getExpectedResult())
                .version(domain.getVersion() != null ? domain.getVersion() : 1)
                .createdAt(domain.getCreatedAt())
                .updatedAt(domain.getUpdatedAt())
                .deletedAt(domain.getDeletedAt())
                .build();
    }

    public TestRun toDomain(TestRunJpaEntity entity) {
        if (entity == null)
            return null;
        return TestRun.builder()
                .id(entity.getId())
                .organizationId(entity.getOrganizationId())
                .workspaceId(entity.getWorkspaceId())
                .scope(entity.getScope())
                .repositoryId(entity.getRepositoryId())
                .commitSha(entity.getCommitSha() != null ? entity.getCommitSha().trim() : null)
                .pullRequestNumber(entity.getPullRequestNumber())
                .workflowRunId(entity.getWorkflowRunId())
                .status(entity.getStatus() != null ? TestRunStatus.valueOf(entity.getStatus()) : TestRunStatus.RUNNING)
                .totalTests(entity.getTotalTests())
                .passedTests(entity.getPassedTests())
                .failedTests(entity.getFailedTests())
                .skippedTests(entity.getSkippedTests())
                .durationMs(entity.getDurationMs())
                .startedAt(entity.getStartedAt())
                .completedAt(entity.getCompletedAt())
                .createdAt(entity.getCreatedAt())
                .workflowName(entity.getWorkflowName())
                .runNumber(entity.getRunNumber())
                .githubRunStatus(entity.getGithubRunStatus())
                .conclusion(entity.getConclusion())
                .headBranch(entity.getHeadBranch())
                .triggerEvent(entity.getTriggerEvent())
                .htmlUrl(entity.getHtmlUrl())
                .testPlanId(entity.getTestPlanId())
                .executionMode(entity.getExecutionMode())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public TestRunJpaEntity toEntity(TestRun domain) {
        if (domain == null)
            return null;
        return TestRunJpaEntity.builder()
                .id(domain.getId())
                .organizationId(domain.getOrganizationId())
                .workspaceId(domain.getWorkspaceId())
                .scope(domain.getScope() != null ? domain.getScope() : "ORGANIZATION")
                .repositoryId(domain.getRepositoryId())
                .commitSha(domain.getCommitSha() != null ? domain.getCommitSha().trim() : null)
                .pullRequestNumber(domain.getPullRequestNumber())
                .workflowRunId(domain.getWorkflowRunId())
                .status(domain.getStatus() != null ? domain.getStatus().name() : "RUNNING")
                .totalTests(domain.getTotalTests() != null ? domain.getTotalTests() : 0)
                .passedTests(domain.getPassedTests() != null ? domain.getPassedTests() : 0)
                .failedTests(domain.getFailedTests() != null ? domain.getFailedTests() : 0)
                .skippedTests(domain.getSkippedTests() != null ? domain.getSkippedTests() : 0)
                .durationMs(domain.getDurationMs() != null ? domain.getDurationMs() : 0L)
                .startedAt(domain.getStartedAt())
                .completedAt(domain.getCompletedAt())
                .createdAt(domain.getCreatedAt())
                .workflowName(domain.getWorkflowName())
                .runNumber(domain.getRunNumber())
                .githubRunStatus(domain.getGithubRunStatus())
                .conclusion(domain.getConclusion())
                .headBranch(domain.getHeadBranch())
                .triggerEvent(domain.getTriggerEvent())
                .htmlUrl(domain.getHtmlUrl())
                .testPlanId(domain.getTestPlanId())
                .executionMode(domain.getExecutionMode() != null ? domain.getExecutionMode() : "AUTOMATED")
                .updatedAt(domain.getUpdatedAt())
                .build();
    }

    public TestResult toDomain(TestResultJpaEntity entity) {
        if (entity == null)
            return null;
        return TestResult.builder()
                .id(entity.getId())
                .organizationId(entity.getOrganizationId())
                .workspaceId(entity.getWorkspaceId())
                .scope(entity.getScope())
                .testRunId(entity.getTestRunId())
                .testCaseId(entity.getTestCaseId())
                .status(entity.getStatus() != null ? TestResultStatus.valueOf(entity.getStatus())
                        : TestResultStatus.PASSED)
                .durationMs(entity.getDurationMs())
                .errorMessage(entity.getErrorMessage())
                .stackTrace(entity.getStackTrace())
                .notes(entity.getNotes())
                .executedBy(entity.getExecutedBy())
                .stepResultsJson(entity.getStepResultsJson())
                .attemptNumber(entity.getAttemptNumber() != null ? entity.getAttemptNumber() : 1)
                .isFlaky(Boolean.TRUE.equals(entity.getIsFlaky()))
                .failureFingerprint(entity.getFailureFingerprint())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    public TestResultJpaEntity toEntity(TestResult domain) {
        if (domain == null)
            return null;
        return TestResultJpaEntity.builder()
                .id(domain.getId())
                .organizationId(domain.getOrganizationId())
                .workspaceId(domain.getWorkspaceId())
                .scope(domain.getScope() != null ? domain.getScope()
                        : (domain.getOrganizationId() != null ? "ORGANIZATION" : "PERSONAL"))
                .testRunId(domain.getTestRunId())
                .testCaseId(domain.getTestCaseId())
                .status(domain.getStatus() != null ? domain.getStatus().name() : "PASSED")
                .durationMs(domain.getDurationMs() != null ? domain.getDurationMs() : 0L)
                .errorMessage(domain.getErrorMessage())
                .stackTrace(domain.getStackTrace())
                .notes(domain.getNotes())
                .executedBy(domain.getExecutedBy())
                .stepResultsJson(domain.getStepResultsJson())
                .attemptNumber(domain.getAttemptNumber() != null ? domain.getAttemptNumber() : 1)
                .isFlaky(Boolean.TRUE.equals(domain.getIsFlaky()))
                .failureFingerprint(domain.getFailureFingerprint())
                .createdAt(domain.getCreatedAt())
                .build();
    }

    public TestPlan toDomain(TestPlanJpaEntity entity) {
        if (entity == null)
            return null;
        return TestPlan.builder()
                .id(entity.getId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .scope(entity.getScope())
                .projectId(entity.getProjectId())
                .name(entity.getName())
                .description(entity.getDescription())
                .targetRelease(entity.getTargetRelease())
                .status(entity.getStatus() != null ? TestPlanStatus.valueOf(entity.getStatus()) : TestPlanStatus.DRAFT)
                .createdBy(entity.getCreatedBy())
                .suiteIds(entity.getSuiteIds() != null ? List.copyOf(entity.getSuiteIds()) : List.of())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .deletedAt(entity.getDeletedAt())
                .build();
    }

    public TestPlanJpaEntity toEntity(TestPlan domain) {
        if (domain == null)
            return null;
        return TestPlanJpaEntity.builder()
                .id(domain.getId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .scope(domain.getScope() != null ? domain.getScope()
                        : (domain.getOrganizationId() != null ? "ORGANIZATION" : "PERSONAL"))
                .projectId(domain.getProjectId())
                .name(domain.getName())
                .description(domain.getDescription())
                .targetRelease(domain.getTargetRelease())
                .status(domain.getStatus() != null ? domain.getStatus().name() : "DRAFT")
                .createdBy(domain.getCreatedBy())
                .suiteIds(domain.getSuiteIds() != null ? new LinkedHashSet<>(domain.getSuiteIds())
                        : new LinkedHashSet<>())
                .createdAt(domain.getCreatedAt())
                .updatedAt(domain.getUpdatedAt())
                .deletedAt(domain.getDeletedAt())
                .build();
    }
}
