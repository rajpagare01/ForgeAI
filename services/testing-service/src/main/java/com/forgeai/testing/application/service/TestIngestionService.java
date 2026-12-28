package com.forgeai.testing.application.service;

import com.forgeai.testing.application.command.RecordTestResultItem;
import com.forgeai.testing.domain.exception.ResourceNotFoundException;
import com.forgeai.testing.domain.model.TestCase;
import com.forgeai.testing.domain.model.TestResult;
import com.forgeai.testing.domain.model.TestRun;
import com.forgeai.testing.domain.model.TestSuite;
import com.forgeai.testing.domain.repository.TestCaseRepository;
import com.forgeai.testing.domain.repository.TestResultRepository;
import com.forgeai.testing.domain.repository.TestRunRepository;
import com.forgeai.testing.domain.repository.TestSuiteRepository;
import com.forgeai.testing.infrastructure.parser.JunitXmlParser;
import com.forgeai.testing.infrastructure.parser.ReportFormat;
import com.forgeai.testing.infrastructure.parser.TestReportParser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class TestIngestionService {

    private static final int MAX_MAP_ENTRIES = 10_000;

    private final TestRunRepository testRunRepository;
    private final TestSuiteRepository testSuiteRepository;
    private final TestCaseRepository testCaseRepository;
    private final TestResultRepository testResultRepository;
    private final JunitXmlParser junitXmlParser;
    private final java.util.concurrent.ConcurrentHashMap<String, Object> upsertLocks =
            new java.util.concurrent.ConcurrentHashMap<>();

    @Autowired(required = false)
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    @Autowired(required = false)
    private List<TestReportParser> reportParsers = List.of();

    @Autowired(required = false)
    private FlakyTestDetectionService flakyTestDetectionService;

    @Autowired(required = false)
    private TestRunEventStreamService eventStreamService;

    @Transactional
    public int ingestBatch(UUID organizationId, UUID runId, List<RecordTestResultItem> items) {
        return ingestBatch(organizationId, organizationId, "ORGANIZATION", runId, items);
    }

    @Transactional
    public int ingestBatch(UUID workspaceId, UUID organizationId, String scope, UUID runId, List<RecordTestResultItem> items) {
        UUID effectiveWsId = organizationId != null ? organizationId : workspaceId;
        if (effectiveWsId == null) {
            throw new IllegalArgumentException("Workspace ID or Organization ID must be provided via tenant context");
        }
        String effectiveScope = organizationId != null ? "ORGANIZATION" : (scope != null ? scope : "PERSONAL");

        if (items == null || items.isEmpty()) {
            return 0;
        }

        TestRun run = testRunRepository.findByIdAndWorkspaceId(runId, effectiveWsId)
                .orElseThrow(() -> new ResourceNotFoundException("Test run not found: " + runId));

        Map<String, TestSuite> suiteCache = new HashMap<>();
        Map<String, TestCase> caseCache = new HashMap<>();
        List<TestResult> resultsToSave = new ArrayList<>(items.size());
        Instant now = Instant.now();

        for (RecordTestResultItem item : items) {
            String suiteName = (item.suiteName() != null && !item.suiteName().isBlank())
                    ? item.suiteName()
                    : "default-suite";

            // 1. Get or create TestSuite
            TestSuite suite = suiteCache.computeIfAbsent(suiteName, name -> {
                TestSuite resolved = resolveOrCreateSuite(effectiveWsId, organizationId, effectiveScope, run.getRepositoryId(), name, now);
                if (resolved != null && resolved.getId() != null) {
                    preloadSuiteTestCases(resolved.getId(), caseCache);
                }
                return resolved;
            });

            // 2. Get or create TestCase
            String effectiveTestName = (item.testName() != null && !item.testName().isBlank())
                    ? item.testName()
                    : "VerificationTestCase";
            String caseKey = suite.getId() + "#" + effectiveTestName + "#" + (item.classname() != null ? item.classname() : "");
            TestCase testCase = caseCache.computeIfAbsent(caseKey, k ->
                    resolveOrCreateTestCase(effectiveWsId, organizationId, effectiveScope, suite.getId(),
                            effectiveTestName, item.classname(), item.requirementKey(), now));
            if (item.requirementKey() != null && !item.requirementKey().equals(testCase.getRequirementKey())) {
                testCase.setRequirementKey(item.requirementKey());
                TestCase updated = testCaseRepository.save(testCase);
                if (updated != null) {
                    testCase = updated;
                    caseCache.put(caseKey, updated);
                }
            }

            String fingerprint = (item.status() == com.forgeai.testing.domain.model.TestResultStatus.FAILED
                    || item.status() == com.forgeai.testing.domain.model.TestResultStatus.BLOCKED)
                    ? FailureFingerprintUtil.computeFingerprint(item.errorMessage(), item.stackTrace())
                    : null;

            // 3. Assemble TestResult
            TestResult result = TestResult.builder()
                    .organizationId(organizationId)
                    .workspaceId(effectiveWsId)
                    .scope(effectiveScope)
                    .testRunId(run.getId())
                    .testCaseId(testCase.getId())
                    .status(item.status())
                    .durationMs(item.durationMs() != null ? item.durationMs() : 0L)
                    .errorMessage(item.errorMessage())
                    .stackTrace(item.stackTrace())
                    .attemptNumber(item.attemptNumber() != null ? item.attemptNumber() : 1)
                    .isFlaky(false)
                    .failureFingerprint(fingerprint)
                    .createdAt(now)
                    .build();

            resultsToSave.add(result);
        }

        if (flakyTestDetectionService != null) {
            flakyTestDetectionService.evaluateAndMarkFlakiness(effectiveWsId, run, resultsToSave);
        }

        testResultRepository.saveAll(resultsToSave);
        log.info("Ingested {} test results for runId={}, wsId={}, orgId={}", resultsToSave.size(), runId, effectiveWsId, organizationId);
        if (eventStreamService != null) {
            eventStreamService.publish(new com.forgeai.testing.presentation.dto.TestRunStreamEvent(
                    "RUN_RESULTS_INGESTED",
                    effectiveWsId,
                    run.getId(),
                    run.getRepositoryId(),
                    run.getStatus() != null ? run.getStatus().name() : "RUNNING",
                    Map.of("ingestedCount", resultsToSave.size()),
                    now));
        }
        return resultsToSave.size();
    }

    @Transactional
    public int ingestJunitXml(UUID organizationId, UUID runId, byte[] xmlBytes) {
        return ingestJunitXml(organizationId, organizationId, "ORGANIZATION", runId, xmlBytes);
    }

    @Transactional
    public int ingestJunitXml(UUID workspaceId, UUID organizationId, String scope, UUID runId, byte[] xmlBytes) {
        return ingestReport(workspaceId, organizationId, scope, runId, ReportFormat.JUNIT_XML, xmlBytes);
    }

    @Transactional
    public int ingestReport(UUID workspaceId, UUID organizationId, String scope, UUID runId,
                            ReportFormat format, byte[] payload) {
        ReportFormat effectiveFormat = format != null ? format : ReportFormat.JUNIT_XML;
        TestReportParser parser = resolveParser(effectiveFormat);
        List<JunitXmlParser.ParsedSuite> parsedSuites = parser.parse(payload);
        List<RecordTestResultItem> items = new ArrayList<>();

        for (JunitXmlParser.ParsedSuite suite : parsedSuites) {
            for (JunitXmlParser.ParsedCase c : suite.getCases()) {
                items.add(new RecordTestResultItem(
                        suite.getName(),
                        c.getName(),
                        c.getClassname(),
                        c.getRequirementKey(),
                        c.getStatus(),
                        c.getDurationMs(),
                        c.getErrorMessage(),
                        c.getStackTrace(),
                        c.getAttemptNumber() != null ? c.getAttemptNumber() : 1
                ));
            }
        }

        return ingestBatch(workspaceId, organizationId, scope, runId, items);
    }

    private TestReportParser resolveParser(ReportFormat format) {
        if (reportParsers != null) {
            for (TestReportParser p : reportParsers) {
                if (p.getFormat() == format) {
                    return p;
                }
            }
        }
        if (format == ReportFormat.JUNIT_XML) {
            return junitXmlParser;
        }
        throw new IllegalArgumentException("Unsupported test report format: " + format);
    }

    private TestSuite resolveOrCreateSuite(UUID effectiveWsId, UUID organizationId, String effectiveScope,
                                           UUID repositoryId, String name, Instant now) {
        String lockKey = "suite:" + effectiveWsId + ":" + repositoryId + ":" + name;
        if (upsertLocks.size() > MAX_MAP_ENTRIES) {
            upsertLocks.clear();
        }
        synchronized (upsertLocks.computeIfAbsent(lockKey, k -> new Object())) {
            return testSuiteRepository.findByWorkspaceIdAndRepositoryIdAndName(effectiveWsId, repositoryId, name)
                    .orElseGet(() -> {
                        try {
                            TestSuite toSave = TestSuite.builder()
                                    .organizationId(organizationId)
                                    .workspaceId(effectiveWsId)
                                    .scope(effectiveScope)
                                    .repositoryId(repositoryId)
                                    .name(name)
                                    .framework("JUNIT")
                                    .createdAt(now)
                                    .updatedAt(now)
                                    .build();
                            return saveInNewTxIfAvailable(() -> testSuiteRepository.save(toSave));
                        } catch (org.springframework.dao.DataIntegrityViolationException ex) {
                            return testSuiteRepository.findByWorkspaceIdAndRepositoryIdAndName(effectiveWsId, repositoryId, name)
                                    .orElseThrow(() -> ex);
                        }
                    });
        }
    }

    private void preloadSuiteTestCases(UUID suiteId, Map<String, TestCase> caseCache) {
        List<TestCase> existingCases = testCaseRepository.findAllBySuiteId(suiteId);
        if (existingCases == null) {
            return;
        }
        for (TestCase tc : existingCases) {
            String key = suiteId + "#" + tc.getName() + "#" + (tc.getClassname() != null ? tc.getClassname() : "");
            caseCache.putIfAbsent(key, tc);
        }
    }

    private TestCase resolveOrCreateTestCase(UUID effectiveWsId, UUID organizationId, String effectiveScope,
                                             UUID suiteId, String effectiveTestName, String classname,
                                             String requirementKey, Instant now) {
        String lockKey = "case:" + suiteId + ":" + effectiveTestName + ":" + (classname != null ? classname : "");
        if (upsertLocks.size() > MAX_MAP_ENTRIES) {
            upsertLocks.clear();
        }
        synchronized (upsertLocks.computeIfAbsent(lockKey, k -> new Object())) {
            Optional<TestCase> existingOpt = testCaseRepository.findBySuiteIdAndNameAndClassname(suiteId, effectiveTestName, classname);
            if (existingOpt.isPresent()) {
                TestCase existing = existingOpt.get();
                if (requirementKey != null && !requirementKey.equals(existing.getRequirementKey())) {
                    existing.setRequirementKey(requirementKey);
                    return testCaseRepository.save(existing);
                }
                return existing;
            }
            try {
                TestCase toSave = TestCase.builder()
                        .organizationId(organizationId)
                        .workspaceId(effectiveWsId)
                        .scope(effectiveScope)
                        .suiteId(suiteId)
                        .name(effectiveTestName)
                        .classname(classname)
                        .requirementKey(requirementKey)
                        .createdAt(now)
                        .updatedAt(now)
                        .build();
                return saveInNewTxIfAvailable(() -> testCaseRepository.save(toSave));
            } catch (org.springframework.dao.DataIntegrityViolationException ex) {
                return testCaseRepository.findBySuiteIdAndNameAndClassname(suiteId, effectiveTestName, classname)
                        .orElseThrow(() -> ex);
            }
        }
    }

    private <T> T saveInNewTxIfAvailable(java.util.function.Supplier<T> action) {
        if (transactionManager != null) {
            org.springframework.transaction.support.TransactionTemplate tx =
                    new org.springframework.transaction.support.TransactionTemplate(transactionManager);
            tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            return tx.execute(status -> action.get());
        }
        return action.get();
    }
}
