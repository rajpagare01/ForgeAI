package com.forgeai.testing.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CoverageFileEntry {
    private String filePath;
    private Integer linesCovered;
    private Integer linesTotal;
    private BigDecimal lineCoveragePct;
    private BigDecimal branchCoveragePct;
    private BigDecimal methodCoveragePct;
}
