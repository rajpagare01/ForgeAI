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
public class PlaywrightJsonParser implements TestReportParser {

    private final ObjectMapper objectMapper;

    @Override
    public ReportFormat getFormat() {
        return ReportFormat.PLAYWRIGHT_JSON;
    }

    @Override
    public List<JunitXmlParser.ParsedSuite> parse(byte[] payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            if (!root.has("suites") || !root.get("suites").isArray()) {
                throw new IllegalArgumentException("Invalid Playwright JSON: missing 'suites' array");
            }
            List<JunitXmlParser.ParsedSuite> parsedSuites = new ArrayList<>();
            for (JsonNode suiteNode : root.get("suites")) {
                collectSuite(suiteNode, null, parsedSuites);
            }
            return parsedSuites;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid Playwright JSON report: " + e.getMessage(), e);
        }
    }

    private void collectSuite(JsonNode suiteNode, String parentTitle, List<JunitXmlParser.ParsedSuite> out) {
        String rawTitle = suiteNode.path("title").asText("");
        String suiteName = !rawTitle.isBlank()
                ? (parentTitle != null && !parentTitle.isBlank() ? parentTitle + " > " + rawTitle : rawTitle)
                : nonBlankOr(suiteNode.path("file").asText(null), nonBlankOr(parentTitle, "playwright-suite"));
        String classname = suiteNode.path("file").asText(suiteName);

        List<JunitXmlParser.ParsedCase> cases = new ArrayList<>();
        if (suiteNode.has("specs") && suiteNode.get("specs").isArray()) {
            for (JsonNode specNode : suiteNode.get("specs")) {
                String specTitle = nonBlankOr(specNode.path("title").asText(null), "playwright-spec");
                String specFile = nonBlankOr(specNode.path("file").asText(null), classname);
                if (specNode.has("tests") && specNode.get("tests").isArray()) {
                    for (JsonNode testNode : specNode.get("tests")) {
                        JsonNode resultsNode = testNode.get("results");
                        if (resultsNode != null && resultsNode.isArray() && !resultsNode.isEmpty()) {
                            int attempt = 0;
                            for (JsonNode resNode : resultsNode) {
                                attempt++;
                                String rawStatus = resNode.path("status").asText("passed").toLowerCase(Locale.ROOT);
                                TestResultStatus status = mapStatus(rawStatus);
                                long durationMs = resNode.path("duration").asLong(0L);
                                String errMsg = null;
                                String stack = null;
                                if (resNode.has("error") && resNode.get("error").isObject()) {
                                    errMsg = resNode.get("error").path("message").asText(null);
                                    stack = resNode.get("error").path("stack").asText(null);
                                } else if (resNode.has("errors") && resNode.get("errors").isArray()
                                        && !resNode.get("errors").isEmpty()) {
                                    JsonNode firstErr = resNode.get("errors").get(0);
                                    errMsg = firstErr.path("message").asText(null);
                                    stack = firstErr.path("stack").asText(null);
                                }
                                cases.add(JunitXmlParser.ParsedCase.builder()
                                        .name(specTitle)
                                        .classname(specFile)
                                        .requirementKey(SecureXmlParserHelper.extractRequirementKey(specTitle + " " + specFile))
                                        .status(status)
                                        .durationMs(durationMs)
                                        .errorMessage(errMsg)
                                        .stackTrace(stack)
                                        .attemptNumber(attempt)
                                        .build());
                            }
                        } else {
                            boolean ok = specNode.path("ok").asBoolean(true);
                            cases.add(JunitXmlParser.ParsedCase.builder()
                                    .name(specTitle)
                                    .classname(specFile)
                                    .requirementKey(SecureXmlParserHelper.extractRequirementKey(specTitle + " " + specFile))
                                    .status(ok ? TestResultStatus.PASSED : TestResultStatus.FAILED)
                                    .durationMs(0L)
                                    .attemptNumber(1)
                                    .build());
                        }
                    }
                }
            }
        }

        if (!cases.isEmpty()) {
            out.add(JunitXmlParser.ParsedSuite.builder().name(suiteName).cases(cases).build());
        }
        if (suiteNode.has("suites") && suiteNode.get("suites").isArray()) {
            for (JsonNode child : suiteNode.get("suites")) {
                collectSuite(child, suiteName, out);
            }
        }
    }

    private TestResultStatus mapStatus(String raw) {
        return switch (raw) {
            case "passed" -> TestResultStatus.PASSED;
            case "skipped", "interrupted" -> TestResultStatus.SKIPPED;
            default -> TestResultStatus.FAILED;
        };
    }

    private String nonBlankOr(String v, String fallback) {
        return (v != null && !v.isBlank()) ? v.trim() : fallback;
    }
}
