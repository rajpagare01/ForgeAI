package com.forgeai.testing.infrastructure.parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.domain.model.TestResultStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
@RequiredArgsConstructor
public class JestJsonParser implements TestReportParser {

    private final ObjectMapper objectMapper;

    @Override
    public ReportFormat getFormat() {
        return ReportFormat.JEST_JSON;
    }

    @Override
    public List<JunitXmlParser.ParsedSuite> parse(byte[] payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            JsonNode testResults = root.get("testResults");
            if (testResults == null || !testResults.isArray()) {
                throw new IllegalArgumentException("Invalid Jest JSON: missing 'testResults' array");
            }

            List<JunitXmlParser.ParsedSuite> suites = new ArrayList<>();
            for (JsonNode suiteNode : testResults) {
                String fileName = suiteNode.path("name").asText("jest-suite");
                if (fileName.isBlank()) fileName = "jest-suite";

                List<JunitXmlParser.ParsedCase> cases = new ArrayList<>();
                JsonNode assertions = suiteNode.get("assertionResults");
                if (assertions != null && assertions.isArray()) {
                    for (JsonNode assertion : assertions) {
                        String name = assertion.path("fullName").asText("");
                        if (name.isBlank()) {
                            name = assertion.path("title").asText("unnamed-jest-test");
                        }
                        String rawStatus = assertion.path("status").asText("passed").toLowerCase(Locale.ROOT);
                        TestResultStatus status = switch (rawStatus) {
                            case "passed" -> TestResultStatus.PASSED;
                            case "pending", "skipped", "todo", "disabled" -> TestResultStatus.SKIPPED;
                            default -> TestResultStatus.FAILED;
                        };
                        long durationMs = assertion.path("duration").asLong(0L);

                        String errMsg = null;
                        String stack = null;
                        JsonNode failureMessages = assertion.get("failureMessages");
                        if (failureMessages != null && failureMessages.isArray() && !failureMessages.isEmpty()) {
                            String joined = failureMessages.get(0).asText("");
                            int nl = joined.indexOf('\n');
                            errMsg = nl > 0 ? joined.substring(0, nl).trim() : joined;
                            stack = joined;
                        }

                        cases.add(JunitXmlParser.ParsedCase.builder()
                                .name(name)
                                .classname(fileName)
                                .requirementKey(SecureXmlParserHelper.extractRequirementKey(name + " " + fileName))
                                .status(status)
                                .durationMs(durationMs)
                                .errorMessage(errMsg)
                                .stackTrace(stack)
                                .attemptNumber(1)
                                .build());
                    }
                }
                suites.add(JunitXmlParser.ParsedSuite.builder().name(fileName).cases(cases).build());
            }
            return suites;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid Jest JSON report: " + e.getMessage(), e);
        }
    }
}
