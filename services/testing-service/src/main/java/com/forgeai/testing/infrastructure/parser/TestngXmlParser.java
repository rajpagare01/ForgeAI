package com.forgeai.testing.infrastructure.parser;

import com.forgeai.testing.domain.model.TestResultStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Slf4j
@Component
public class TestngXmlParser implements TestReportParser {

    @Override
    public ReportFormat getFormat() {
        return ReportFormat.TESTNG_XML;
    }

    @Override
    public List<JunitXmlParser.ParsedSuite> parse(byte[] payload) {
        List<JunitXmlParser.ParsedSuite> suites = new ArrayList<>();
        try {
            Document doc = SecureXmlParserHelper.parseXmlSecurely(payload);
            NodeList suiteNodes = doc.getElementsByTagName("suite");
            if (suiteNodes.getLength() == 0) {
                throw new IllegalArgumentException("No <suite> elements found in TestNG XML report");
            }
            for (int i = 0; i < suiteNodes.getLength(); i++) {
                Element suiteElem = (Element) suiteNodes.item(i);
                String suiteName = nonBlankOr(suiteElem.getAttribute("name"), "testng-suite");
                List<JunitXmlParser.ParsedCase> cases = new ArrayList<>();

                NodeList classNodes = suiteElem.getElementsByTagName("class");
                for (int c = 0; c < classNodes.getLength(); c++) {
                    Element classElem = (Element) classNodes.item(c);
                    String className = nonBlankOr(classElem.getAttribute("name"), suiteName);
                    NodeList methodNodes = classElem.getElementsByTagName("test-method");
                    for (int m = 0; m < methodNodes.getLength(); m++) {
                        Element methodElem = (Element) methodNodes.item(m);
                        if ("true".equalsIgnoreCase(methodElem.getAttribute("is-config"))) {
                            continue;
                        }
                        cases.add(parseMethod(methodElem, className));
                    }
                }
                suites.add(JunitXmlParser.ParsedSuite.builder().name(suiteName).cases(cases).build());
            }
            return suites;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to parse TestNG XML report", e);
            throw new IllegalArgumentException("Invalid TestNG XML report: " + e.getMessage(), e);
        }
    }

    private JunitXmlParser.ParsedCase parseMethod(Element methodElem, String className) {
        String name = nonBlankOr(methodElem.getAttribute("name"), "unnamed-testng-method");
        String statusStr = nonBlankOr(methodElem.getAttribute("status"), "PASS").toUpperCase(Locale.ROOT);
        TestResultStatus status = switch (statusStr) {
            case "PASS", "PASSED" -> TestResultStatus.PASSED;
            case "FAIL", "FAILED" -> TestResultStatus.FAILED;
            default -> TestResultStatus.SKIPPED;
        };

        long durationMs = 0L;
        String dur = methodElem.getAttribute("duration-ms");
        if (dur != null && !dur.isBlank()) {
            try {
                durationMs = Long.parseLong(dur.trim());
            } catch (NumberFormatException ignored) {}
        }

        String errorMessage = null;
        String stackTrace = null;
        NodeList exceptions = methodElem.getElementsByTagName("exception");
        if (exceptions.getLength() > 0) {
            Element exElem = (Element) exceptions.item(0);
            errorMessage = textOfChild(exElem, "message");
            if (errorMessage == null || errorMessage.isBlank()) {
                errorMessage = exElem.getAttribute("class");
            }
            stackTrace = textOfChild(exElem, "full-stacktrace");
            if (stackTrace == null || stackTrace.isBlank()) {
                stackTrace = textOfChild(exElem, "short-stacktrace");
            }
        }

        return JunitXmlParser.ParsedCase.builder()
                .name(name)
                .classname(className)
                .requirementKey(SecureXmlParserHelper.extractRequirementKey(name + " " + className))
                .status(status)
                .durationMs(durationMs)
                .errorMessage(errorMessage)
                .stackTrace(stackTrace)
                .attemptNumber(1)
                .build();
    }

    private String textOfChild(Element parent, String tagName) {
        NodeList nodes = parent.getElementsByTagName(tagName);
        if (nodes.getLength() > 0 && nodes.item(0).getTextContent() != null) {
            return nodes.item(0).getTextContent().trim();
        }
        return null;
    }

    private String nonBlankOr(String v, String fallback) {
        return (v != null && !v.isBlank()) ? v.trim() : fallback;
    }
}
