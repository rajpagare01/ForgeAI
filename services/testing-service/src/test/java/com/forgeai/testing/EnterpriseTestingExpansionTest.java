package com.forgeai.testing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.application.service.QualityGateService;
import com.forgeai.testing.domain.model.TestPlanStatus;
import com.forgeai.testing.domain.model.TestResult;
import com.forgeai.testing.domain.model.TestResultStatus;
import com.forgeai.testing.domain.model.TestRun;
import com.forgeai.testing.domain.model.TestRunStatus;
import com.forgeai.testing.domain.repository.TestResultRepository;
import com.forgeai.testing.domain.repository.TestRunRepository;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataOutboxEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EnterpriseTestingExpansionTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TestRunRepository testRunRepository;

    @Autowired
    private TestResultRepository testResultRepository;

    @Autowired
    private SpringDataOutboxEventRepository outboxEventRepository;

    @Test
    @DisplayName("Phase 1: Suite/Case CRUD, optimistic locking, soft delete, TestPlan launch, Manual execution, and paginated search")
    void phase1CrudPlansManualExecutionAndPagination() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID foreignWsId = UUID.randomUUID();
        UUID repoId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        // 1. Create Suite
        MvcResult suiteRes = mockMvc.perform(post("/api/v1/test-suites")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "repositoryId", repoId,
                                "name", "Manual Checkout Suite",
                                "framework", "MANUAL",
                                "executionType", "MANUAL",
                                "priority", "HIGH",
                                "tags", List.of("checkout", "uat")
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(1))
                .andReturn();
        UUID suiteId = UUID.fromString(objectMapper.readTree(suiteRes.getResponse().getContentAsString()).get("id").asText());

        // 2. Patch Suite -> version increments; stale version -> 409 Conflict
        mockMvc.perform(patch("/api/v1/test-suites/{id}", suiteId)
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Updated description\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));

        mockMvc.perform(patch("/api/v1/test-suites/{id}", suiteId)
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Stale update\",\"version\":1}"))
                .andExpect(status().isConflict());

        // 3. Create 2 manual test cases + update case 1
        MvcResult case1Res = mockMvc.perform(post("/api/v1/test-cases")
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "suiteId", suiteId,
                                "name", "Verify card payment flow",
                                "requirementKey", "req-301",
                                "priority", "CRITICAL",
                                "executionType", "MANUAL",
                                "steps", List.of(Map.of("stepNumber", 1, "action", "Enter card", "expectedResult", "Accepted")),
                                "expectedResult", "Order confirmed"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.requirementKey").value("REQ-301"))
                .andExpect(jsonPath("$.version").value(1))
                .andReturn();
        UUID case1Id = UUID.fromString(objectMapper.readTree(case1Res.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(patch("/api/v1/test-cases/{id}", case1Id)
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedResult\":\"Order confirmed with receipt\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));

        MvcResult case2Res = mockMvc.perform(post("/api/v1/test-cases")
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "suiteId", suiteId,
                                "name", "Verify coupon discount error",
                                "priority", "MEDIUM",
                                "executionType", "MANUAL"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID case2Id = UUID.fromString(objectMapper.readTree(case2Res.getResponse().getContentAsString()).get("id").asText());

        // 4. Create Test Plan & Launch Manual Run
        MvcResult planRes = mockMvc.perform(post("/api/v1/test-plans")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "projectId", projectId,
                                "name", "Release v2.1 UAT Plan",
                                "targetRelease", "v2.1.0",
                                "status", "ACTIVE",
                                "suiteIds", List.of(suiteId)
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.suiteIds", hasSize(1)))
                .andReturn();
        UUID planId = UUID.fromString(objectMapper.readTree(planRes.getResponse().getContentAsString()).get("id").asText());

        // Foreign tenant cannot see the test plan
        mockMvc.perform(get("/api/v1/test-plans/{id}", planId)
                        .header("X-Workspace-Id", foreignWsId.toString())
                        .header("X-Workspace-Scope", "PERSONAL"))
                .andExpect(status().isNotFound());

        MvcResult launchedRunRes = mockMvc.perform(post("/api/v1/test-plans/{planId}/runs", planId)
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.testPlanId").value(planId.toString()))
                .andExpect(jsonPath("$.executionMode").value("MANUAL"))
                .andExpect(jsonPath("$.totalTests").value(2))
                .andReturn();
        UUID runId = UUID.fromString(objectMapper.readTree(launchedRunRes.getResponse().getContentAsString()).get("id").asText());

        // 5. Record Manual Execution (case1 PASSED, case2 BLOCKED -> completeRun=true)
        mockMvc.perform(post("/api/v1/test-runs/{runId}/manual-results", runId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "completeRun", true,
                                "results", List.of(
                                        Map.of("testCaseId", case1Id, "status", "PASSED", "durationMs", 1500, "notes", "Looks good"),
                                        Map.of("testCaseId", case2Id, "status", "BLOCKED", "durationMs", 300, "notes", "Staging promo API down", "errorMessage", "502 from promo service")
                                )
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        mockMvc.perform(get("/api/v1/test-runs/{runId}", runId)
                        .header("X-Org-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.passedTests").value(1))
                .andExpect(jsonPath("$.skippedTests").value(1));

        // 6. Paginated & Filtered search on /results
        mockMvc.perform(get("/api/v1/test-runs/{runId}/results", runId)
                        .header("X-Org-Id", orgId.toString())
                        .param("status", "BLOCKED")
                        .param("q", "coupon")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("BLOCKED"));

        // 7. Soft delete case2 & verify excluded from active list while audit/results remain
        mockMvc.perform(delete("/api/v1/test-cases/{id}", case2Id)
                        .header("X-Org-Id", orgId.toString()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/test-cases")
                        .header("X-Org-Id", orgId.toString())
                        .param("suiteId", suiteId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    @DisplayName("Phase 2: All 7 report formats parse cleanly and XXE is rejected on TestNG XML")
    void phase2MultiFormatParsersAndXxeRejection() throws Exception {
        UUID personalWsId = UUID.randomUUID();
        UUID repoId = UUID.randomUUID();

        // Create Personal Workspace TestRun
        MvcResult runRes = mockMvc.perform(post("/api/v1/test-runs")
                        .header("X-Workspace-Id", personalWsId.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "repositoryId", repoId,
                                "commitSha", "aaaaaaa111111111111111111111111111111111"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID runId = UUID.fromString(objectMapper.readTree(runRes.getResponse().getContentAsString()).get("id").asText());

        // 1. XXE attack against TestNG XML MUST be rejected with 400
        String xxeTestNg = """
                <?xml version="1.0"?>
                <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
                <testng-results><suite name="S"><test name="T"><class name="C"><test-method name="&xxe;" status="PASS" duration-ms="10"/></class></test></suite></testng-results>
                """;
        mockMvc.perform(post("/api/v1/test-runs/{runId}/reports?format=TESTNG_XML", runId)
                        .header("X-Workspace-Id", personalWsId.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .contentType(MediaType.APPLICATION_XML)
                        .content(xxeTestNg))
                .andExpect(status().isBadRequest());

        // 2. Valid TESTNG_XML
        String validTestNg = """
                <testng-results>
                  <suite name="TestNGSuite">
                    <test name="Auth">
                      <class name="com.forgeai.TestNgAuth">
                        <test-method name="before" is-config="true" status="PASS" duration-ms="2"/>
                        <test-method name="testLogin_REQ-500" status="PASS" duration-ms="25"/>
                      </class>
                    </test>
                  </suite>
                </testng-results>
                """;
        mockMvc.perform(post("/api/v1/test-runs/{runId}/reports?format=TESTNG_XML", runId)
                        .header("X-Workspace-Id", personalWsId.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .contentType(MediaType.APPLICATION_XML)
                        .content(validTestNg))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.ingestedCount").value(1));

        // 3. PLAYWRIGHT_JSON (with flake retry attempts: attempt 1 FAILED, attempt 2 PASSED -> automatically flagged flaky)
        String playwrightJson = """
                {
                  "suites": [
                    {
                      "title": "checkout.spec.ts",
                      "file": "tests/checkout.spec.ts",
                      "specs": [
                        {
                          "title": "renders cart REQ-501",
                          "tests": [
                            {
                              "results": [
                                {"status": "failed", "duration": 120, "error": {"message": "Timeout at 2026-01-01T12:00:00Z", "stack": "Error\\n at checkout.spec.ts:45"}},
                                {"status": "passed", "duration": 95}
                              ]
                            }
                          ]
                        }
                      ]
                    }
                  ]
                }
                """;
        mockMvc.perform(post("/api/v1/test-runs/{runId}/reports?format=PLAYWRIGHT_JSON", runId)
                        .header("X-Workspace-Id", personalWsId.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(playwrightJson))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.ingestedCount").value(2));

        // 4. JEST_JSON
        String jestJson = """
                {
                  "testResults": [
                    {
                      "name": "src/auth.test.ts",
                      "assertionResults": [
                        {"fullName": "auth rejects expired jwt", "status": "failed", "duration": 14, "failureMessages": ["Expected 401\\nat Object.<anonymous> (src/auth.test.ts:12:5)"]}
                      ]
                    }
                  ]
                }
                """;
        mockMvc.perform(post("/api/v1/test-runs/{runId}/reports?format=JEST_JSON", runId)
                        .header("X-Workspace-Id", personalWsId.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jestJson))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.ingestedCount").value(1));

        // 5. PYTEST_JSON
        String pytestJson = """
                {
                  "tests": [
                    {"nodeid": "tests/test_api.py::test_health", "outcome": "passed", "call": {"duration": 0.042}}
                  ]
                }
                """;
        mockMvc.perform(post("/api/v1/test-runs/{runId}/reports?format=PYTEST_JSON", runId)
                        .header("X-Workspace-Id", personalWsId.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pytestJson))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.ingestedCount").value(1));

        // 6. ALLURE_JSON
        String allureJson = """
                [{"name": "testAllureCheck", "status": "passed", "start": 1000, "stop": 1080, "labels": [{"name": "suite", "value": "AllureSuite"}]}]
                """;
        mockMvc.perform(post("/api/v1/test-runs/{runId}/reports?format=ALLURE_JSON", runId)
                        .header("X-Workspace-Id", personalWsId.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(allureJson))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.ingestedCount").value(1));

        // 7. SARIF_JSON
        String sarifJson = """
                {"runs": [{"tool": {"driver": {"name": "Semgrep"}}, "results": [{"ruleId": "SEC-XSS", "level": "error", "message": {"text": "Unsafe DOM write"}, "locations": [{"physicalLocation": {"artifactLocation": {"uri": "app.tsx"}, "region": {"startLine": 88}}}]}]}]}
                """;
        mockMvc.perform(post("/api/v1/test-runs/{runId}/reports?format=SARIF_JSON", runId)
                        .header("X-Workspace-Id", personalWsId.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sarifJson))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.ingestedCount").value(1));

        // Verify flakyOnly=true returns Playwright flaky attempts (and not Jest)
        mockMvc.perform(get("/api/v1/test-runs/{runId}/results", runId)
                        .header("X-Workspace-Id", personalWsId.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .param("flakyOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    @DisplayName("Phase 2+3: Coverage XML XXE rejection, Quality Gate evaluation + quarantine exclusion + outbox event + Artifacts path traversal & isolation")
    void phase2And3CoverageQualityGateQuarantineDiffAndArtifacts() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID otherOrgId = UUID.randomUUID();
        UUID repoId = UUID.randomUUID();

        // Run 1 (baseline): testA PASSED, testB FAILED
        MvcResult run1Res = mockMvc.perform(post("/api/v1/test-runs")
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "repositoryId", repoId,
                                "commitSha", "1111111111111111111111111111111111111111"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID run1Id = UUID.fromString(objectMapper.readTree(run1Res.getResponse().getContentAsString()).get("id").asText());

        String run1Junit = """
                <testsuite name="CoreSuite">
                  <testcase name="testA_REQ-10" classname="CoreTest" time="0.100"/>
                  <testcase name="testB_REQ-11" classname="CoreTest" time="0.100">
                    <failure message="timeout at 2026-01-01T10:00:00Z">at CoreTest.java:22</failure>
                  </testcase>
                </testsuite>
                """;
        mockMvc.perform(post("/api/v1/test-runs/{id}/reports?format=JUNIT_XML", run1Id)
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_XML)
                        .content(run1Junit))
                .andExpect(status().isAccepted());
        mockMvc.perform(post("/api/v1/test-runs/{id}/complete", run1Id).header("X-Org-Id", orgId.toString()))
                .andExpect(status().isOk());

        // Run 2: testA FAILED (regression!), testB PASSED (fixed!), testFlaky PASSED then failed in next step
        MvcResult run2Res = mockMvc.perform(post("/api/v1/test-runs")
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "repositoryId", repoId,
                                "commitSha", "2222222222222222222222222222222222222222"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID run2Id = UUID.fromString(objectMapper.readTree(run2Res.getResponse().getContentAsString()).get("id").asText());

        String run2Junit = """
                <testsuite name="CoreSuite">
                  <testcase name="testA_REQ-10" classname="CoreTest" time="0.650">
                    <failure message="NullPointer on order 9f1c2e4b-1111-2222-3333-444455556666">at Service.java:99</failure>
                  </testcase>
                  <testcase name="testB_REQ-11" classname="CoreTest" time="0.090"/>
                </testsuite>
                """;
        mockMvc.perform(post("/api/v1/test-runs/{id}/reports?format=JUNIT_XML", run2Id)
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_XML)
                        .content(run2Junit))
                .andExpect(status().isAccepted());
        mockMvc.perform(post("/api/v1/test-runs/{id}/complete", run2Id).header("X-Org-Id", orgId.toString()))
                .andExpect(status().isOk());

        // Compare Run2 vs Run1
        MvcResult compareRes = mockMvc.perform(get("/api/v1/test-runs/{runId}/compare", run2Id)
                        .header("X-Org-Id", orgId.toString())
                        .param("baselineRunId", run1Id.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.newFailuresCount").value(1))
                .andExpect(jsonPath("$.summary.newlyFixedCount").value(1))
                .andExpect(jsonPath("$.summary.failureClustersCount").value(1))
                .andReturn();

        JsonNode diffJson = objectMapper.readTree(compareRes.getResponse().getContentAsString());
        UUID testACaseId = UUID.fromString(diffJson.get("newFailures").get(0).get("testCaseId").asText());

        // XXE rejection on JaCoCo & Cobertura
        String xxeJacoco = "<!DOCTYPE report [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><report name=\"x\"/>";
        mockMvc.perform(post("/api/v1/test-runs/{runId}/coverage?format=JACOCO_XML", run2Id)
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_XML)
                        .content(xxeJacoco))
                .andExpect(status().isBadRequest());

        String xxeCobertura = "<!DOCTYPE coverage [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><coverage/>";
        mockMvc.perform(post("/api/v1/test-runs/{runId}/coverage?format=COBERTURA_XML", run2Id)
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_XML)
                        .content(xxeCobertura))
                .andExpect(status().isBadRequest());

        // Valid JaCoCo XML (90% line coverage) + LCOV check on Run1
        String jacocoXml = """
                <report name="forgeai">
                  <package name="com/forgeai">
                    <sourcefile name="OrderService.java">
                      <counter type="LINE" missed="10" covered="90"/>
                      <counter type="BRANCH" missed="4" covered="16"/>
                      <counter type="METHOD" missed="1" covered="9"/>
                    </sourcefile>
                  </package>
                  <counter type="LINE" missed="10" covered="90"/>
                  <counter type="BRANCH" missed="4" covered="16"/>
                  <counter type="METHOD" missed="1" covered="9"/>
                </report>
                """;
        mockMvc.perform(post("/api/v1/test-runs/{runId}/coverage?format=JACOCO_XML", run2Id)
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_XML)
                        .content(jacocoXml))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lineCoveragePct").value(90.0))
                .andExpect(jsonPath("$.branchCoveragePct").value(80.0))
                .andExpect(jsonPath("$.fileBreakdown", hasSize(1)));

        String lcov = "SF:src/App.tsx\nLF:20\nLH:18\nBRF:4\nBRH:3\nend_of_record\n";
        mockMvc.perform(post("/api/v1/test-runs/{runId}/coverage?format=LCOV", run1Id)
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(lcov))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lineCoveragePct").value(90.0));

        // Create strict Quality Gate (minPassRate=95%, minLineCoverage=85%, failOnNewRegressions=true, ignoreQuarantinedFlaky=true)
        MvcResult policyRes = mockMvc.perform(post("/api/v1/testing/quality-gates")
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Production Release Gate",
                                "minPassRatePct", new BigDecimal("95.00"),
                                "minLineCoveragePct", new BigDecimal("85.00"),
                                "failOnNewRegressions", true,
                                "ignoreQuarantinedFlaky", true,
                                "active", true
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID policyId = UUID.fromString(objectMapper.readTree(policyRes.getResponse().getContentAsString()).get("id").asText());

        // Evaluate BEFORE quarantine -> FAILED
        mockMvc.perform(get("/api/v1/test-runs/{runId}/quality-gate", run2Id)
                        .header("X-Org-Id", orgId.toString())
                        .param("policyId", policyId.toString())
                        .param("baselineRunId", run1Id.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.violations", hasSize(greaterThanOrEqualTo(1))));

        // Verify QualityGateEvaluatedEvent emitted via outbox
        assertThat(outboxEventRepository.findAll())
                .anyMatch(e -> "QUALITY_GATE_EVALUATED".equals(e.getEventType())
                        && run2Id.toString().equals(e.getAggregateId()));

        // Quarantine testACaseId -> Quality Gate ignores quarantined failure and PASSES!
        mockMvc.perform(post("/api/v1/test-cases/{caseId}/quarantine", testACaseId)
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Investigating upstream flakiness\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(get("/api/v1/test-runs/{runId}/quality-gate", run2Id)
                        .header("X-Org-Id", orgId.toString())
                        .param("policyId", policyId.toString())
                        .param("baselineRunId", run1Id.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PASSED"))
                .andExpect(jsonPath("$.ignoredQuarantinedFailures").value(1));

        // Artifact upload + path traversal rejection + cross-tenant download protection
        MvcResult run2ResultsRes = mockMvc.perform(get("/api/v1/test-runs/{runId}/results", run2Id)
                        .header("X-Org-Id", orgId.toString()))
                .andReturn();
        UUID resultId = UUID.fromString(objectMapper.readTree(run2ResultsRes.getResponse().getContentAsString()).get(0).get("id").asText());

        MockMultipartFile traversalFile = new MockMultipartFile(
                "file", "../secrets.png", "image/png", "png".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/v1/test-runs/{runId}/results/{resultId}/artifacts", run2Id, resultId)
                        .file(traversalFile)
                        .header("X-Org-Id", orgId.toString()))
                .andExpect(status().isBadRequest());

        MockMultipartFile exeFile = new MockMultipartFile(
                "file", "payload.exe", "application/octet-stream", "mz".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/v1/test-runs/{runId}/results/{resultId}/artifacts", run2Id, resultId)
                        .file(exeFile)
                        .header("X-Org-Id", orgId.toString()))
                .andExpect(status().isBadRequest());

        MockMultipartFile validPng = new MockMultipartFile(
                "file", "failure-screenshot.png", "image/png", "fakepngbytes".getBytes(StandardCharsets.UTF_8));
        MvcResult artifactRes = mockMvc.perform(multipart("/api/v1/test-runs/{runId}/results/{resultId}/artifacts", run2Id, resultId)
                        .file(validPng)
                        .param("artifactType", "SCREENSHOT")
                        .header("X-Org-Id", orgId.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fileName").value("failure-screenshot.png"))
                .andReturn();
        UUID artifactId = UUID.fromString(objectMapper.readTree(artifactRes.getResponse().getContentAsString()).get("id").asText());

        // Same tenant can download; different tenant gets 404
        mockMvc.perform(get("/api/v1/testing/artifacts/{artifactId}/download", artifactId)
                        .header("X-Org-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(content().bytes("fakepngbytes".getBytes(StandardCharsets.UTF_8)));

        mockMvc.perform(get("/api/v1/testing/artifacts/{artifactId}/download", artifactId)
                        .header("X-Org-Id", otherOrgId.toString()))
                .andExpect(status().isNotFound());

        // Cross-tenant isolation check on coverage & quality gates & quarantined cases
        mockMvc.perform(get("/api/v1/test-runs/{runId}/coverage", run2Id).header("X-Org-Id", otherOrgId.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/testing/quality-gates").header("X-Org-Id", otherOrgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(post("/api/v1/test-cases/{caseId}/quarantine", testACaseId).header("X-Org-Id", otherOrgId.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Phase 4: Analytics MTTF & duration regressions (>2.5x p95 and >=500ms) & unconfigured trigger 503")
    void phase4AnalyticsDurationRegressionsAndTrigger503() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID repoId = UUID.randomUUID();

        // Create suite + slow case
        MvcResult suiteRes = mockMvc.perform(post("/api/v1/test-suites")
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("repositoryId", repoId, "name", "PerfSuite"))))
                .andExpect(status().isCreated()).andReturn();
        UUID suiteId = UUID.fromString(objectMapper.readTree(suiteRes.getResponse().getContentAsString()).get("id").asText());

        MvcResult caseRes = mockMvc.perform(post("/api/v1/test-cases")
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("suiteId", suiteId, "name", "slowQueryTest", "requirementKey", "REQ-PERF-1"))))
                .andExpect(status().isCreated()).andReturn();
        UUID caseId = UUID.fromString(objectMapper.readTree(caseRes.getResponse().getContentAsString()).get("id").asText());

        Instant t0 = Instant.now().minus(5, ChronoUnit.HOURS);
        TestRun r1 = testRunRepository.save(TestRun.builder()
                .workspaceId(orgId).organizationId(orgId).scope("ORGANIZATION").repositoryId(repoId)
                .commitSha("1000000000000000000000000000000000000001").status(TestRunStatus.FAILED)
                .totalTests(1).failedTests(1).durationMs(100L).startedAt(t0).createdAt(t0).build());
        testResultRepository.save(TestResult.builder()
                .workspaceId(orgId).organizationId(orgId).scope("ORGANIZATION").testRunId(r1.getId()).testCaseId(caseId)
                .status(TestResultStatus.FAILED).durationMs(100L).createdAt(t0).build());

        Instant t1 = t0.plus(2, ChronoUnit.HOURS);
        TestRun r2 = testRunRepository.save(TestRun.builder()
                .workspaceId(orgId).organizationId(orgId).scope("ORGANIZATION").repositoryId(repoId)
                .commitSha("1000000000000000000000000000000000000002").status(TestRunStatus.PASSED)
                .totalTests(1).passedTests(1).durationMs(110L).startedAt(t1).createdAt(t1).build());
        testResultRepository.save(TestResult.builder()
                .workspaceId(orgId).organizationId(orgId).scope("ORGANIZATION").testRunId(r2.getId()).testCaseId(caseId)
                .status(TestResultStatus.PASSED).durationMs(110L).createdAt(t1).build());

        Instant t2 = t1.plus(1, ChronoUnit.HOURS);
        TestRun r3 = testRunRepository.save(TestRun.builder()
                .workspaceId(orgId).organizationId(orgId).scope("ORGANIZATION").repositoryId(repoId)
                .commitSha("1000000000000000000000000000000000000003").status(TestRunStatus.PASSED)
                .totalTests(1).passedTests(1).durationMs(750L).startedAt(t2).createdAt(t2).build());
        testResultRepository.save(TestResult.builder()
                .workspaceId(orgId).organizationId(orgId).scope("ORGANIZATION").testRunId(r3.getId()).testCaseId(caseId)
                .status(TestResultStatus.PASSED).durationMs(750L).createdAt(t2).build());

        // Analytics Trends (MTTF = 2.0 hours, top failing requirement REQ-PERF-1)
        mockMvc.perform(get("/api/v1/testing/analytics/trends")
                        .header("X-Org-Id", orgId.toString())
                        .param("repositoryId", repoId.toString())
                        .param("days", "30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRuns").value(3))
                .andExpect(jsonPath("$.mttfHours").value(2.0))
                .andExpect(jsonPath("$.topFailingRequirements[0].requirementKey").value("REQ-PERF-1"));

        // Duration Regressions (750ms vs p95 110ms -> 6.82x > 2.5x and >= 500ms)
        mockMvc.perform(get("/api/v1/testing/analytics/duration-regressions")
                        .header("X-Org-Id", orgId.toString())
                        .param("repositoryId", repoId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].testCaseId").value(caseId.toString()))
                .andExpect(jsonPath("$[0].latestDurationMs").value(750))
                .andExpect(jsonPath("$[0].historicalP95Ms").value(110));

        // Unconfigured CI Trigger -> clear 503 Service Unavailable
        mockMvc.perform(post("/api/v1/testing/triggers/dispatch")
                        .header("X-Org-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "repositoryId", repoId,
                                "branch", "main"
                        ))))
                .andExpect(status().isServiceUnavailable());

        // GDPR Org purge removes runs, suites, and artifacts cleanly while preserving immutable audit log
        mockMvc.perform(delete("/internal/purge/" + orgId)
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runsDeleted").value(3))
                .andExpect(jsonPath("$.suitesDeleted").value(1));

        mockMvc.perform(get("/api/v1/testing/analytics/trends")
                        .header("X-Org-Id", orgId.toString())
                        .param("repositoryId", repoId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRuns").value(0));

        // Immutable audit trail preserves ORGANIZATION_PURGED entry
        mockMvc.perform(get("/internal/operations/audit-events")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-ForgeAI-Internal", "forgeai-dev-internal-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].eventType", hasItem("ORGANIZATION_PURGED")));
    }
}
