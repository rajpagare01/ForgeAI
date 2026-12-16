package com.forgeai.testing.infrastructure.parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.domain.model.TestResultStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
@RequiredArgsConstructor
public class AllureJsonParser implements TestReportParser {

    private final ObjectMapper objectMapper;

    @Override
    public ReportFormat getFormat() {
        return ReportFormat.ALLURE_JSON;
    }

    @Override
    public List<JunitXmlParser.ParsedSuite> parse(byte[] payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            List<JsonNode> items = new ArrayList<>();
            if (root.isArray()) {
                root.forEach(items::add);
            } else if (root.has("results") && root.get("results").isArray()) {
                root.get("results").forEach(items::add);
            } else if (root.isObject() && (root.has("name") || root.has("fullName") || root.has("status"))) {
                items.add(root);
            } else {
                throw new IllegalArgumentException("Invalid Allure JSON: expected result object, array, or 'results' field");
            }

            Map<String, List<JunitXmlParser.ParsedCase>> grouped = new LinkedHashMap<>();
            for (JsonNode item : items) {
                String suiteName = extractLabel(item, "suite");
                if (suiteName == null || suiteName.isBlank()) {
                    suiteName = "allure-suite";
                }
                String className = extractLabel(item, "testClass");
                if (className == null || className.isBlank()) {
                    className = item.path("fullName").asText(suiteName);
                }
                String name = item.path("name").asText("");
                if (name.isBlank()) {
                    name = item.path("fullName").asText("unnamed-allure-test");
                }
                String rawStatus = item.path("status").asText("passed").toLowerCase(Locale.ROOT);
                TestResultStatus status = switch (rawStatus) {
                    case "passed" -> TestResultStatus.PASSED;
                    case "skipped" -> TestResultStatus.SKIPPED;
                    default -> TestResultStatus.FAILED;
                };

                long start = item.path("start").asLong(0L);
                long stop = item.path("stop").asLong(0L);
                long durationMs = stop >= start ? (stop - start) : 0L;

                String errMsg = null;
                String stack = null;
                if (item.has("statusDetails") && item.get("statusDetails").isObject()) {
                    errMsg = item.get("statusDetails").path("message").asText(null);
                    stack = item.get("statusDetails").path("trace").asText(null);
                }

                String reqKey = extractLabel(item, "requirement");
                if (reqKey == null) {
                    reqKey = SecureXmlParserHelper.extractRequirementKey(name + " " + className);
                }

                grouped.computeIfAbsent(suiteName, k -> new ArrayList<>())
                        .add(JunitXmlParser.ParsedCase.builder()
                                .name(name)
                                .classname(className)
                                .requirementKey(reqKey)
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
            throw new IllegalArgumentException("Invalid Allure JSON report: " + e.getMessage(), e);
        }
    }

    private String extractLabel(JsonNode item, String labelName) {
        JsonNode labels = item.get("labels");
        if (labels != null && labels.isArray()) {
            for (JsonNode label : labels) {
                if (labelName.equalsIgnoreCase(label.path("name").asText())) {
                    String val = label.path("value").asText(null);
                    if (val != null && !val.isBlank()) {
                        return val.trim();
                    }
                }
            }
        }
        return null;
    }
}
