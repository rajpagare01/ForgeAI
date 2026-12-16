package com.forgeai.testing.infrastructure.parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.domain.model.TestResultStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
@RequiredArgsConstructor
public class PytestJsonParser implements TestReportParser {

    private final ObjectMapper objectMapper;

    @Override
    public ReportFormat getFormat() {
        return ReportFormat.PYTEST_JSON;
    }

    @Override
    public List<JunitXmlParser.ParsedSuite> parse(byte[] payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            JsonNode testsNode = root.get("tests");
            if (testsNode == null || !testsNode.isArray()) {
                throw new IllegalArgumentException("Invalid Pytest JSON: missing 'tests' array");
            }

            Map<String, List<JunitXmlParser.ParsedCase>> grouped = new LinkedHashMap<>();
            for (JsonNode testNode : testsNode) {
                String nodeId = testNode.path("nodeid").asText("pytest::unnamed_test");
                int sep = nodeId.indexOf("::");
                String suiteName = sep > 0 ? nodeId.substring(0, sep) : "pytest-suite";
                String testName = sep > 0 ? nodeId.substring(sep + 2) : nodeId;

                String outcome = testNode.path("outcome").asText("passed").toLowerCase(Locale.ROOT);
                TestResultStatus status = switch (outcome) {
                    case "passed", "xfailed" -> TestResultStatus.PASSED;
                    case "skipped" -> TestResultStatus.SKIPPED;
                    default -> TestResultStatus.FAILED;
                };

                JsonNode phase = testNode.has("call") && testNode.get("call").isObject()
                        ? testNode.get("call")
                        : (testNode.has("setup") ? testNode.get("setup") : null);

                long durationMs = 0L;
                String errMsg = null;
                String stack = null;
                if (phase != null) {
                    durationMs = (long) (phase.path("duration").asDouble(0.0) * 1000.0);
                    if (phase.has("crash") && phase.get("crash").isObject()) {
                        errMsg = phase.get("crash").path("message").asText(null);
                    }
                    stack = phase.path("longrepr").asText(null);
                    if ((errMsg == null || errMsg.isBlank()) && stack != null && !stack.isBlank()) {
                        int nl = stack.indexOf('\n');
                        errMsg = nl > 0 ? stack.substring(0, nl).trim() : stack;
                    }
                }

                grouped.computeIfAbsent(suiteName, k -> new ArrayList<>())
                        .add(JunitXmlParser.ParsedCase.builder()
                                .name(testName)
                                .classname(suiteName)
                                .requirementKey(SecureXmlParserHelper.extractRequirementKey(nodeId))
                                .status(status)
                                .durationMs(durationMs)
                                .errorMessage(errMsg)
                                .stackTrace(stack)
                                .attemptNumber(1)
                                .build());
            }

            List<JunitXmlParser.ParsedSuite> suites = new ArrayList<>();
            grouped.forEach((name, cases) ->
                    suites.add(JunitXmlParser.ParsedSuite.builder().name(name).cases(cases).build()));
            return suites;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid Pytest JSON report: " + e.getMessage(), e);
        }
    }
}
