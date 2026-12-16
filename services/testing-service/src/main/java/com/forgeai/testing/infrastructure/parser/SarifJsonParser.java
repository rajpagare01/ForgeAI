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
public class SarifJsonParser implements TestReportParser {

    private final ObjectMapper objectMapper;

    @Override
    public ReportFormat getFormat() {
        return ReportFormat.SARIF_JSON;
    }

    @Override
    public List<JunitXmlParser.ParsedSuite> parse(byte[] payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            JsonNode runs = root.get("runs");
            if (runs == null || !runs.isArray()) {
                throw new IllegalArgumentException("Invalid SARIF JSON: missing 'runs' array");
            }

            List<JunitXmlParser.ParsedSuite> suites = new ArrayList<>();
            int runIdx = 0;
            for (JsonNode run : runs) {
                runIdx++;
                String toolName = run.path("tool").path("driver").path("name").asText("sarif-analyzer-" + runIdx);
                if (toolName.isBlank()) {
                    toolName = "sarif-analyzer-" + runIdx;
                }

                List<JunitXmlParser.ParsedCase> cases = new ArrayList<>();
                JsonNode results = run.get("results");
                if (results != null && results.isArray() && !results.isEmpty()) {
                    int idx = 0;
                    for (JsonNode res : results) {
                        idx++;
                        String ruleId = res.path("ruleId").asText("SARIF-RULE-" + idx);
                        String level = res.path("level").asText("warning").toLowerCase(Locale.ROOT);
                        String message = res.path("message").path("text").asText(ruleId);

                        String location = toolName;
                        JsonNode locs = res.get("locations");
                        if (locs != null && locs.isArray() && !locs.isEmpty()) {
                            JsonNode phys = locs.get(0).path("physicalLocation");
                            String uri = phys.path("artifactLocation").path("uri").asText("");
                            int startLine = phys.path("region").path("startLine").asInt(0);
                            if (!uri.isBlank()) {
                                location = startLine > 0 ? uri + ":" + startLine : uri;
                            }
                        }

                        TestResultStatus status = switch (level) {
                            case "error", "warning" -> TestResultStatus.FAILED;
                            case "none" -> TestResultStatus.PASSED;
                            default -> TestResultStatus.SKIPPED;
                        };

                        String testName = ruleId + " (" + location + ")";
                        cases.add(JunitXmlParser.ParsedCase.builder()
                                .name(testName)
                                .classname(location)
                                .requirementKey(SecureXmlParserHelper.extractRequirementKey(ruleId + " " + message))
                                .status(status)
                                .durationMs(0L)
                                .errorMessage(status == TestResultStatus.FAILED ? message : null)
                                .stackTrace(status == TestResultStatus.FAILED ? location + " [" + ruleId + "]" : null)
                                .attemptNumber(1)
                                .build());
                    }
                } else {
                    cases.add(JunitXmlParser.ParsedCase.builder()
                            .name(toolName + " clean verification")
                            .classname(toolName)
                            .status(TestResultStatus.PASSED)
                            .durationMs(0L)
                            .attemptNumber(1)
                            .build());
                }

                suites.add(JunitXmlParser.ParsedSuite.builder().name(toolName).cases(cases).build());
            }
            return suites;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid SARIF JSON report: " + e.getMessage(), e);
        }
    }
}
