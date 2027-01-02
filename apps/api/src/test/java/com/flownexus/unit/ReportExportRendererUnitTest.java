package com.flownexus.unit;

import com.flownexus.modules.reportingexport.application.ReportArtifactStorage;
import com.flownexus.modules.reportingexport.application.ReportExportRenderer;
import com.flownexus.modules.reportingexport.application.ReportQueryService;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportExportRendererUnitTest {

    private final ReportExportRenderer renderer = new ReportExportRenderer();

    @Test
    void csvEscapesSpecialCharsAndPreventsFormulaInjection() {
        var result = new ReportQueryService.QueryResult(
                "TEST_RPT", "Test Report", "ORGANIZATION",
                List.of("name", "note", "amount"),
                List.of(
                        Map.of("name", "=CMD|'/C calc'!A0", "note", "Hello, \"World\"", "amount", 42),
                        Map.of("name", "+1+1", "note", "@SUM(1,2)", "amount", 100)
                ),
                2, Map.of());

        String csv = new String(renderer.renderCsv(result), StandardCharsets.UTF_8);
        assertThat(csv).contains("'=CMD|'/C calc'!A0");
        assertThat(csv).contains("\"Hello, \"\"World\"\"\"");
        assertThat(csv).contains("'+1+1");
        assertThat(csv).contains("'@SUM(1,2)");
    }

    @Test
    void xlsxAndPdfRenderValidArtifacts() throws Exception {
        var result = new ReportQueryService.QueryResult(
                "MFG_SALES_ORDERS", "Manufacturing Sales Orders", "MANUFACTURING",
                List.of("orderNumber", "orderedQty", "balanced"),
                List.of(Map.of("orderNumber", "SO-10000", "orderedQty", 10000L, "balanced", true)),
                1, Map.of());

        byte[] xlsxBytes = renderer.renderXlsx(result);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxBytes))) {
            assertThat(wb.getSheetAt(0).getRow(1).getCell(0).getStringCellValue()).isEqualTo("SO-10000");
            assertThat(wb.getSheetAt(0).getRow(1).getCell(1).getNumericCellValue()).isEqualTo(10000.0);
            assertThat(wb.getSheetAt(0).getRow(1).getCell(2).getBooleanCellValue()).isTrue();
        }

        byte[] pdfBytes = renderer.renderPdf(result, "Apex Electricals", "status=COMPLETED");
        String pdfHeader = new String(pdfBytes, 0, Math.min(5, pdfBytes.length), StandardCharsets.US_ASCII);
        assertThat(pdfHeader).isEqualTo("%PDF-");
    }

    @Test
    void artifactStorageBlocksPathTraversal(@TempDir Path tempDir) {
        ReportArtifactStorage storage = new ReportArtifactStorage(tempDir.toString());
        UUID tenantId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        String key = storage.store(tenantId, jobId, "csv", "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8));
        assertThat(storage.load(key)).isNotEmpty();

        assertThatThrownBy(() -> storage.load("../secret.txt")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> storage.load("/etc/passwd")).isInstanceOf(SecurityException.class);
    }
}
