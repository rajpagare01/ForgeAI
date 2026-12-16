package com.forgeai.testing.application.service;

import com.forgeai.testing.domain.exception.ResourceNotFoundException;
import com.forgeai.testing.domain.model.*;
import com.forgeai.testing.domain.repository.CoverageReportRepository;
import com.forgeai.testing.domain.repository.TestRunRepository;
import com.forgeai.testing.infrastructure.parser.SecureXmlParserHelper;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class CoverageParserService {

    private final CoverageReportRepository coverageReportRepository;
    private final TestRunRepository testRunRepository;
    private final TenantScopeHelper tenantScopeHelper;
    private final AuditService auditService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TestRunEventStreamService eventStreamService;

    @Value
    @Builder
    public static class CoverageTrendPoint {
        UUID coverageReportId;
        UUID testRunId;
        UUID repositoryId;
        String commitSha;
        String branch;
        CoverageFormat format;
        BigDecimal lineCoveragePct;
        BigDecimal branchCoveragePct;
        BigDecimal methodCoveragePct;
        Integer linesCovered;
        Integer linesTotal;
        Instant createdAt;
    }

    @Transactional
    public CoverageReport ingestCoverage(UUID workspaceId, UUID organizationId, String scope,
                                         UUID runId, CoverageFormat format, String branch, byte[] payload) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestRun run = testRunRepository.findByIdAndWorkspaceId(runId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test run not found: " + runId));

        if (payload == null || payload.length == 0) {
            throw new IllegalArgumentException("Coverage report payload must not be empty");
        }
        CoverageFormat effectiveFormat = format != null ? format : CoverageFormat.JACOCO_XML;

        ParsedCoverage parsed = switch (effectiveFormat) {
            case JACOCO_XML -> parseJacocoXml(payload);
            case COBERTURA_XML -> parseCoberturaXml(payload);
            case LCOV -> parseLcov(new String(payload, StandardCharsets.UTF_8));
        };

        CoverageReport report = CoverageReport.builder()
                .workspaceId(tenant.effectiveWorkspaceId())
                .organizationId(tenant.organizationId())
                .scope(tenant.scope())
                .testRunId(run.getId())
                .repositoryId(run.getRepositoryId())
                .commitSha(run.getCommitSha())
                .branch(branch != null && !branch.isBlank() ? branch.trim() : run.getHeadBranch())
                .format(effectiveFormat)
                .lineCoveragePct(parsed.linePct)
                .branchCoveragePct(parsed.branchPct)
                .methodCoveragePct(parsed.methodPct)
                .linesCovered(parsed.linesCovered)
                .linesTotal(parsed.linesTotal)
                .fileBreakdown(parsed.files)
                .createdAt(Instant.now())
                .build();

        CoverageReport saved = coverageReportRepository.save(report);
        if (eventStreamService != null) {
            eventStreamService.publish(new com.forgeai.testing.presentation.dto.TestRunStreamEvent(
                    "COVERAGE_INGESTED",
                    tenant.effectiveWorkspaceId(),
                    run.getId(),
                    run.getRepositoryId(),
                    run.getStatus() != null ? run.getStatus().name() : "RUNNING",
                    Map.of("lineCoveragePct", saved.getLineCoveragePct()),
                    saved.getCreatedAt()));
        }
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.coverage.ingested",
                "COVERAGE_REPORT",
                saved.getId().toString(),
                "INGEST_COVERAGE",
                "SUCCESS",
                Map.of(
                        "runId", run.getId().toString(),
                        "format", effectiveFormat.name(),
                        "lineCoveragePct", saved.getLineCoveragePct().toPlainString()
                )
        );
        return saved;
    }

    @Transactional(readOnly = true)
    public CoverageReport getRunCoverage(UUID workspaceId, UUID organizationId, String scope, UUID runId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        testRunRepository.findByIdAndWorkspaceId(runId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test run not found: " + runId));

        return coverageReportRepository.findLatestByWorkspaceIdAndTestRunId(tenant.effectiveWorkspaceId(), runId)
                .orElseThrow(() -> new ResourceNotFoundException("No coverage report found for test run: " + runId));
    }

    @Transactional(readOnly = true)
    public List<CoverageTrendPoint> getCoverageTrends(UUID workspaceId, UUID organizationId, String scope, UUID repositoryId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        List<CoverageReport> reports = repositoryId != null
                ? coverageReportRepository.findAllByWorkspaceIdAndRepositoryIdOrderByCreatedAtDesc(tenant.effectiveWorkspaceId(), repositoryId)
                : coverageReportRepository.findAllByWorkspaceIdOrderByCreatedAtDesc(tenant.effectiveWorkspaceId());

        return reports.stream()
                .map(r -> CoverageTrendPoint.builder()
                        .coverageReportId(r.getId())
                        .testRunId(r.getTestRunId())
                        .repositoryId(r.getRepositoryId())
                        .commitSha(r.getCommitSha())
                        .branch(r.getBranch())
                        .format(r.getFormat())
                        .lineCoveragePct(r.getLineCoveragePct())
                        .branchCoveragePct(r.getBranchCoveragePct())
                        .methodCoveragePct(r.getMethodCoveragePct())
                        .linesCovered(r.getLinesCovered())
                        .linesTotal(r.getLinesTotal())
                        .createdAt(r.getCreatedAt())
                        .build())
                .toList();
    }

    private record ParsedCoverage(
            BigDecimal linePct,
            BigDecimal branchPct,
            BigDecimal methodPct,
            int linesCovered,
            int linesTotal,
            List<CoverageFileEntry> files
    ) {}

    ParsedCoverage parseJacocoXml(byte[] payload) {
        try {
            Document doc = SecureXmlParserHelper.parseXmlSecurely(payload);
            Element root = doc.getDocumentElement();
            if (!"report".equalsIgnoreCase(root.getNodeName())) {
                throw new IllegalArgumentException("Invalid JaCoCo XML: root element must be <report>");
            }

            List<CoverageFileEntry> files = new ArrayList<>();
            int sumLinesCovered = 0;
            int sumLinesTotal = 0;
            int sumBranchesCovered = 0;
            int sumBranchesTotal = 0;
            int sumMethodsCovered = 0;
            int sumMethodsTotal = 0;

            NodeList packageNodes = root.getElementsByTagName("package");
            for (int p = 0; p < packageNodes.getLength(); p++) {
                Element pkg = (Element) packageNodes.item(p);
                String pkgName = pkg.getAttribute("name");
                NodeList pkgChildren = pkg.getChildNodes();
                for (int c = 0; c < pkgChildren.getLength(); c++) {
                    Node child = pkgChildren.item(c);
                    if (child instanceof Element sf && "sourcefile".equalsIgnoreCase(sf.getNodeName())) {
                        String fileName = sf.getAttribute("name");
                        String fullPath = (pkgName != null && !pkgName.isBlank()) ? pkgName + "/" + fileName : fileName;
                        CounterStats stats = readDirectCounters(sf);
                        sumLinesCovered += stats.lineCovered;
                        sumLinesTotal += stats.lineTotal();
                        sumBranchesCovered += stats.branchCovered;
                        sumBranchesTotal += stats.branchTotal();
                        sumMethodsCovered += stats.methodCovered;
                        sumMethodsTotal += stats.methodTotal();

                        files.add(CoverageFileEntry.builder()
                                .filePath(fullPath)
                                .linesCovered(stats.lineCovered)
                                .linesTotal(stats.lineTotal())
                                .lineCoveragePct(pct(stats.lineCovered, stats.lineTotal()))
                                .branchCoveragePct(pct(stats.branchCovered, stats.branchTotal()))
                                .methodCoveragePct(pct(stats.methodCovered, stats.methodTotal()))
                                .build());
                    }
                }
            }

            CounterStats rootCounters = readDirectCounters(root);
            int finalLinesCovered = rootCounters.lineTotal() > 0 ? rootCounters.lineCovered : sumLinesCovered;
            int finalLinesTotal = rootCounters.lineTotal() > 0 ? rootCounters.lineTotal() : sumLinesTotal;
            int finalBranchesCovered = rootCounters.branchTotal() > 0 ? rootCounters.branchCovered : sumBranchesCovered;
            int finalBranchesTotal = rootCounters.branchTotal() > 0 ? rootCounters.branchTotal() : sumBranchesTotal;
            int finalMethodsCovered = rootCounters.methodTotal() > 0 ? rootCounters.methodCovered : sumMethodsCovered;
            int finalMethodsTotal = rootCounters.methodTotal() > 0 ? rootCounters.methodTotal() : sumMethodsTotal;

            return new ParsedCoverage(
                    pct(finalLinesCovered, finalLinesTotal),
                    pct(finalBranchesCovered, finalBranchesTotal),
                    pct(finalMethodsCovered, finalMethodsTotal),
                    finalLinesCovered,
                    finalLinesTotal,
                    files
            );
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to parse JaCoCo XML coverage report", e);
            throw new IllegalArgumentException("Invalid JaCoCo XML coverage report: " + e.getMessage(), e);
        }
    }

    ParsedCoverage parseCoberturaXml(byte[] payload) {
        try {
            Document doc = SecureXmlParserHelper.parseXmlSecurely(payload);
            Element root = doc.getDocumentElement();
            if (!"coverage".equalsIgnoreCase(root.getNodeName())) {
                throw new IllegalArgumentException("Invalid Cobertura XML: root element must be <coverage>");
            }

            List<CoverageFileEntry> files = new ArrayList<>();
            int sumLinesCovered = 0;
            int sumLinesTotal = 0;
            int sumMethodsCovered = 0;
            int sumMethodsTotal = 0;

            NodeList classNodes = root.getElementsByTagName("class");
            for (int i = 0; i < classNodes.getLength(); i++) {
                Element cls = (Element) classNodes.item(i);
                String filePath = cls.getAttribute("filename");
                if (filePath == null || filePath.isBlank()) {
                    filePath = cls.getAttribute("name");
                }
                int clsCovered = 0;
                int clsTotal = 0;
                NodeList lineNodes = cls.getElementsByTagName("line");
                for (int l = 0; l < lineNodes.getLength(); l++) {
                    Element lineElem = (Element) lineNodes.item(l);
                    clsTotal++;
                    int hits = parseIntOrZero(lineElem.getAttribute("hits"));
                    if (hits > 0) {
                        clsCovered++;
                    }
                }
                sumLinesCovered += clsCovered;
                sumLinesTotal += clsTotal;

                NodeList methodNodes = cls.getElementsByTagName("method");
                for (int m = 0; m < methodNodes.getLength(); m++) {
                    Element methodElem = (Element) methodNodes.item(m);
                    sumMethodsTotal++;
                    double methodLineRate = parseDoubleOrZero(methodElem.getAttribute("line-rate"));
                    if (methodLineRate > 0.0) {
                        sumMethodsCovered++;
                    }
                }

                BigDecimal clsLinePct = clsTotal > 0
                        ? pct(clsCovered, clsTotal)
                        : rateAttrToPct(cls.getAttribute("line-rate"));
                BigDecimal clsBranchPct = rateAttrToPct(cls.getAttribute("branch-rate"));

                files.add(CoverageFileEntry.builder()
                        .filePath(filePath)
                        .linesCovered(clsCovered)
                        .linesTotal(clsTotal)
                        .lineCoveragePct(clsLinePct)
                        .branchCoveragePct(clsBranchPct)
                        .methodCoveragePct(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                        .build());
            }

            int rootLinesCovered = parseIntOrZero(root.getAttribute("lines-covered"));
            int rootLinesValid = parseIntOrZero(root.getAttribute("lines-valid"));
            int finalLinesCovered = rootLinesValid > 0 ? rootLinesCovered : sumLinesCovered;
            int finalLinesTotal = rootLinesValid > 0 ? rootLinesValid : sumLinesTotal;

            BigDecimal linePct = finalLinesTotal > 0
                    ? pct(finalLinesCovered, finalLinesTotal)
                    : rateAttrToPct(root.getAttribute("line-rate"));

            int rootBranchesCovered = parseIntOrZero(root.getAttribute("branches-covered"));
            int rootBranchesValid = parseIntOrZero(root.getAttribute("branches-valid"));
            BigDecimal branchPct = rootBranchesValid > 0
                    ? pct(rootBranchesCovered, rootBranchesValid)
                    : rateAttrToPct(root.getAttribute("branch-rate"));

            BigDecimal methodPct = pct(sumMethodsCovered, sumMethodsTotal);

            return new ParsedCoverage(linePct, branchPct, methodPct, finalLinesCovered, finalLinesTotal, files);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to parse Cobertura XML coverage report", e);
            throw new IllegalArgumentException("Invalid Cobertura XML coverage report: " + e.getMessage(), e);
        }
    }

    ParsedCoverage parseLcov(String lcovText) {
        if (lcovText == null || lcovText.isBlank()) {
            throw new IllegalArgumentException("Empty LCOV coverage report");
        }
        List<CoverageFileEntry> files = new ArrayList<>();
        String currentFile = null;
        int lf = 0, lh = 0, brf = 0, brh = 0, fnf = 0, fnh = 0;

        int totalLinesCovered = 0, totalLines = 0;
        int totalBranchCovered = 0, totalBranches = 0;
        int totalMethodCovered = 0, totalMethods = 0;

        String[] lines = lcovText.split("\\R");
        boolean sawRecordMarker = false;
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.startsWith("SF:")) {
                sawRecordMarker = true;
                currentFile = line.substring(3).trim();
                lf = lh = brf = brh = fnf = fnh = 0;
            } else if (line.startsWith("LF:")) {
                lf = parseIntOrZero(line.substring(3));
            } else if (line.startsWith("LH:")) {
                lh = parseIntOrZero(line.substring(3));
            } else if (line.startsWith("BRF:")) {
                brf = parseIntOrZero(line.substring(4));
            } else if (line.startsWith("BRH:")) {
                brh = parseIntOrZero(line.substring(4));
            } else if (line.startsWith("FNF:")) {
                fnf = parseIntOrZero(line.substring(4));
            } else if (line.startsWith("FNH:")) {
                fnh = parseIntOrZero(line.substring(4));
            } else if (line.equals("end_of_record")) {
                sawRecordMarker = true;
                if (currentFile != null) {
                    files.add(CoverageFileEntry.builder()
                            .filePath(currentFile)
                            .linesCovered(lh)
                            .linesTotal(lf)
                            .lineCoveragePct(pct(lh, lf))
                            .branchCoveragePct(pct(brh, brf))
                            .methodCoveragePct(pct(fnh, fnf))
                            .build());
                }
                totalLinesCovered += lh;
                totalLines += lf;
                totalBranchCovered += brh;
                totalBranches += brf;
                totalMethodCovered += fnh;
                totalMethods += fnf;
                currentFile = null;
            }
        }

        if (!sawRecordMarker) {
            throw new IllegalArgumentException("Invalid LCOV report: no SF:/end_of_record directives found");
        }
        if (currentFile != null) {
            files.add(CoverageFileEntry.builder()
                    .filePath(currentFile)
                    .linesCovered(lh)
                    .linesTotal(lf)
                    .lineCoveragePct(pct(lh, lf))
                    .branchCoveragePct(pct(brh, brf))
                    .methodCoveragePct(pct(fnh, fnf))
                    .build());
            totalLinesCovered += lh;
            totalLines += lf;
            totalBranchCovered += brh;
            totalBranches += brf;
            totalMethodCovered += fnh;
            totalMethods += fnf;
        }

        return new ParsedCoverage(
                pct(totalLinesCovered, totalLines),
                pct(totalBranchCovered, totalBranches),
                pct(totalMethodCovered, totalMethods),
                totalLinesCovered,
                totalLines,
                files
        );
    }

    private static class CounterStats {
        int lineCovered, lineMissed;
        int branchCovered, branchMissed;
        int methodCovered, methodMissed;

        int lineTotal() { return lineCovered + lineMissed; }
        int branchTotal() { return branchCovered + branchMissed; }
        int methodTotal() { return methodCovered + methodMissed; }
    }

    private CounterStats readDirectCounters(Element parent) {
        CounterStats stats = new CounterStats();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element el && "counter".equalsIgnoreCase(el.getNodeName())) {
                String type = el.getAttribute("type");
                int covered = parseIntOrZero(el.getAttribute("covered"));
                int missed = parseIntOrZero(el.getAttribute("missed"));
                switch (type) {
                    case "LINE" -> { stats.lineCovered = covered; stats.lineMissed = missed; }
                    case "BRANCH" -> { stats.branchCovered = covered; stats.branchMissed = missed; }
                    case "METHOD" -> { stats.methodCovered = covered; stats.methodMissed = missed; }
                    default -> {}
                }
            }
        }
        return stats;
    }

    private BigDecimal pct(int covered, int total) {
        if (total <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(covered)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal rateAttrToPct(String raw) {
        double rate = parseDoubleOrZero(raw);
        return BigDecimal.valueOf(rate * 100.0).setScale(2, RoundingMode.HALF_UP);
    }

    private int parseIntOrZero(String s) {
        if (s == null || s.isBlank()) return 0;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private double parseDoubleOrZero(String s) {
        if (s == null || s.isBlank()) return 0.0;
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }
}
