package com.forgeai.testing.infrastructure.parser;

import java.util.List;

public interface TestReportParser {
    ReportFormat getFormat();
    List<JunitXmlParser.ParsedSuite> parse(byte[] payload);
}
