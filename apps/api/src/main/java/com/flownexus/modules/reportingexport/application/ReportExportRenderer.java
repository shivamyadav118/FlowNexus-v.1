package com.flownexus.modules.reportingexport.application;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.HeaderFooter;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Multi-format export engine (CSV, XLSX, PDF) with formula-injection protection,
 * streaming XLSX memory bounds, and paginated PDF layout (P-5).
 */
@Component
public class ReportExportRenderer {

    public record RenderedArtifact(String extension, String contentType, byte[] bytes) {}

    public RenderedArtifact render(String format, ReportQueryService.QueryResult result,
                                   String orgContext, String filtersSummary) {
        String fmt = format == null ? "CSV" : format.trim().toUpperCase();
        return switch (fmt) {
            case "CSV" -> new RenderedArtifact("csv", "text/csv; charset=UTF-8", renderCsv(result));
            case "XLSX" -> new RenderedArtifact(
                    "xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    renderXlsx(result));
            case "PDF" -> new RenderedArtifact("pdf", "application/pdf", renderPdf(result, orgContext, filtersSummary));
            default -> throw new IllegalArgumentException("Unsupported export format: " + format);
        };
    }

    public byte[] renderCsv(ReportQueryService.QueryResult result) {
        StringBuilder sb = new StringBuilder();
        List<String> cols = result.columns();
        for (int i = 0; i < cols.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(escapeCsv(sanitizeFormula(cols.get(i))));
        }
        sb.append('\n');

        for (Map<String, Object> row : result.rows()) {
            for (int i = 0; i < cols.size(); i++) {
                if (i > 0) sb.append(',');
                Object val = row.get(cols.get(i));
                String text = val == null ? "" : sanitizeFormula(String.valueOf(val));
                sb.append(escapeCsv(text));
            }
            sb.append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    public byte[] renderXlsx(ReportQueryService.QueryResult result) {
        SXSSFWorkbook wb = new SXSSFWorkbook(100);
        wb.setCompressTempFiles(true);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Report");
            CellStyle headerStyle = wb.createCellStyle();
            org.apache.poi.ss.usermodel.Font headerFont = wb.createFont();
            headerFont.setBold(true);
            headerStyle.setFont(headerFont);

            List<String> cols = result.columns();
            int[] maxWidths = new int[cols.size()];
            Row header = sheet.createRow(0);
            for (int c = 0; c < cols.size(); c++) {
                String h = cols.get(c);
                Cell cell = header.createCell(c);
                cell.setCellValue(h);
                cell.setCellStyle(headerStyle);
                maxWidths[c] = Math.max(12, Math.min(40, h.length() + 4));
            }

            int rowIdx = 1;
            for (Map<String, Object> dataRow : result.rows()) {
                Row row = sheet.createRow(rowIdx++);
                for (int c = 0; c < cols.size(); c++) {
                    Object val = dataRow.get(cols.get(c));
                    Cell cell = row.createCell(c);
                    if (val instanceof Number num) {
                        cell.setCellValue(num.doubleValue());
                    } else if (val instanceof Boolean b) {
                        cell.setCellValue(b);
                    } else {
                        String str = val == null ? "" : sanitizeFormula(String.valueOf(val));
                        cell.setCellValue(str);
                        maxWidths[c] = Math.max(maxWidths[c], Math.min(40, str.length() + 2));
                    }
                }
            }

            for (int c = 0; c < cols.size(); c++) {
                sheet.setColumnWidth(c, maxWidths[c] * 256);
            }
            wb.write(out);
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to render XLSX export: " + ex.getMessage(), ex);
        } finally {
            wb.dispose();
        }
    }

    public byte[] renderPdf(ReportQueryService.QueryResult result, String orgContext, String filtersSummary) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4.rotate(), 28, 28, 36, 36);
            PdfWriter.getInstance(doc, out);

            HeaderFooter footer = new HeaderFooter(new Phrase("FlowNexus Report  |  Page ",
                    FontFactory.getFont(FontFactory.HELVETICA, 8, Color.DARK_GRAY)), true);
            footer.setAlignment(Element.ALIGN_RIGHT);
            footer.setBorder(com.lowagie.text.Rectangle.NO_BORDER);
            doc.setFooter(footer);

            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14, Color.BLACK);
            Font metaFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.DARK_GRAY);
            Font headFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);
            Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 8, Color.BLACK);

            doc.add(new Paragraph(result.reportName() + " (" + result.reportKey() + ")", titleFont));
            doc.add(new Paragraph("Context: " + (orgContext != null ? orgContext : "Tenant")
                    + "   |   Generated: " + Instant.now()
                    + "   |   Rows: " + result.rows().size() + " / " + result.totalRows(), metaFont));
            doc.add(new Paragraph("Applied Filters: " + (filtersSummary == null || filtersSummary.isBlank() ? "None" : filtersSummary), metaFont));
            doc.add(new Paragraph(" "));

            List<String> cols = result.columns();
            PdfPTable table = new PdfPTable(Math.max(1, cols.size()));
            table.setWidthPercentage(100);
            table.setHeaderRows(1);

            for (String col : cols) {
                PdfPCell cell = new PdfPCell(new Phrase(col, headFont));
                cell.setBackgroundColor(new Color(30, 41, 59));
                cell.setPadding(5);
                table.addCell(cell);
            }

            if (result.rows().isEmpty()) {
                PdfPCell empty = new PdfPCell(new Phrase("No matching records found.", cellFont));
                empty.setColspan(Math.max(1, cols.size()));
                empty.setPadding(6);
                table.addCell(empty);
            } else {
                for (Map<String, Object> row : result.rows()) {
                    for (String col : cols) {
                        Object val = row.get(col);
                        String text = val == null ? "" : String.valueOf(val);
                        PdfPCell cell = new PdfPCell(new Phrase(text, cellFont));
                        cell.setPadding(4);
                        table.addCell(cell);
                    }
                }
            }

            doc.add(table);
            doc.close();
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to render PDF export: " + ex.getMessage(), ex);
        }
    }

    /**
     * Prevents spreadsheet formula injection (CWE-1236) by prefixing dangerous leading characters.
     */
    public static String sanitizeFormula(String value) {
        if (value == null || value.isEmpty()) return "";
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + value;
        }
        return value;
    }

    public static String escapeCsv(String value) {
        if (value == null) return "";
        boolean needsQuotes = value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r");
        String escaped = value.replace("\"", "\"\"");
        return needsQuotes ? "\"" + escaped + "\"" : escaped;
    }
}
