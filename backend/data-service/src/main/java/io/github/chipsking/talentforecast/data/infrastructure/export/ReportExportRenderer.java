package io.github.chipsking.talentforecast.data.infrastructure.export;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.ReportMapper;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class ReportExportRenderer {

    private static final String WINDOWS_CJK_FONT = "C:\\Windows\\Fonts\\simhei.ttf";

    private final ObjectMapper objectMapper;

    public ReportExportRenderer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public ExportedFile render(ReportMapper.ReportRow report, String formatRaw) {
        String format = formatRaw == null ? "docx" : formatRaw.trim().toLowerCase(Locale.ROOT);
        return switch (format) {
            case "docx", "word" -> new ExportedFile(
                    renderDocx(report),
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "report-" + report.id() + ".docx"
            );
            case "xlsx", "excel" -> new ExportedFile(
                    renderXlsx(report),
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "report-" + report.id() + ".xlsx"
            );
            case "pdf" -> new ExportedFile(
                    renderPdf(report),
                    "application/pdf",
                    "report-" + report.id() + ".pdf"
            );
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_EXPORT_FORMAT",
                    "仅支持导出 docx、pdf 或 xlsx 格式，收到: " + formatRaw);
        };
    }

    private byte[] renderDocx(ReportMapper.ReportRow report) {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFParagraph titlePara = doc.createParagraph();
            XWPFRun titleRun = titlePara.createRun();
            titleRun.setBold(true);
            titleRun.setFontSize(16);
            titleRun.setText(report.title());

            XWPFParagraph metaPara = doc.createParagraph();
            metaPara.createRun().setText("报告类型: " + report.reportKind()
                    + (report.reportYear() != null ? " | 报告年度: " + report.reportYear() : "")
                    + " | 状态: " + report.stateCode());

            for (String line : report.reportContent().split("\\R")) {
                XWPFParagraph p = doc.createParagraph();
                p.createRun().setText(line);
            }

            List<FactEntry> facts = readFacts(report.basisJson());
            if (!facts.isEmpty()) {
                XWPFParagraph hdr = doc.createParagraph();
                hdr.createRun().setText("核验事实依据清单：");
                XWPFTable table = doc.createTable(facts.size() + 1, 2);
                table.getRow(0).getCell(0).setText("事实编号");
                table.getRow(0).getCell(1).setText("已核验陈述");
                for (int i = 0; i < facts.size(); i++) {
                    table.getRow(i + 1).getCell(0).setText(facts.get(i).factId());
                    table.getRow(i + 1).getCell(1).setText(facts.get(i).statement());
                }
            }
            doc.write(out);
            return out.toByteArray();
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "EXPORT_DOCX_FAILED", "生成 Word 报告失败", ex);
        }
    }

    private byte[] renderXlsx(ReportMapper.ReportRow report) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet summary = wb.createSheet("ReportSummary");
            Row h = summary.createRow(0);
            h.createCell(0).setCellValue("字段");
            h.createCell(1).setCellValue("内容");

            writeKvRow(summary, 1, "报告编号", String.valueOf(report.id()));
            writeKvRow(summary, 2, "报告标题", report.title());
            writeKvRow(summary, 3, "报告类型", report.reportKind());
            writeKvRow(summary, 4, "报告年度", report.reportYear() == null ? "" : String.valueOf(report.reportYear()));
            writeKvRow(summary, 5, "报告正文与摘要", report.reportContent());

            Sheet factsSheet = wb.createSheet("VerifiedFacts");
            Row fh = factsSheet.createRow(0);
            fh.createCell(0).setCellValue("factId");
            fh.createCell(1).setCellValue("statement");
            List<FactEntry> facts = readFacts(report.basisJson());
            for (int i = 0; i < facts.size(); i++) {
                Row r = factsSheet.createRow(i + 1);
                r.createCell(0).setCellValue(facts.get(i).factId());
                r.createCell(1).setCellValue(facts.get(i).statement());
            }
            wb.write(out);
            return out.toByteArray();
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "EXPORT_XLSX_FAILED", "生成 Excel 报告失败", ex);
        }
    }

    private byte[] renderPdf(ReportMapper.ReportRow report) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            File fontFile = new File(WINDOWS_CJK_FONT);
            boolean hasCjkFont = fontFile.isFile();
            PDFont font = hasCjkFont
                    ? PDType0Font.load(doc, fontFile)
                    : new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            List<String> lines = new ArrayList<>();
            wrapIntoLines(report.title(), 42, lines);
            wrapIntoLines("Kind: " + report.reportKind()
                    + (report.reportYear() != null ? " Year: " + report.reportYear() : ""), 50, lines);
            for (String rawLine : report.reportContent().split("\\R")) {
                wrapIntoLines(rawLine, 46, lines);
            }
            for (FactEntry f : readFacts(report.basisJson())) {
                wrapIntoLines("[" + f.factId() + "] " + f.statement(), 46, lines);
            }

            int idx = 0;
            while (idx < lines.size()) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(font, 11);
                    cs.setLeading(16f);
                    cs.newLineAtOffset(48, 780);
                    int onPage = 0;
                    while (idx < lines.size() && onPage < 42) {
                        String text = lines.get(idx++);
                        if (!hasCjkFont) {
                            text = text.replaceAll("[^\\x20-\\x7E]", "?");
                        }
                        cs.showText(text);
                        cs.newLine();
                        onPage++;
                    }
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "EXPORT_PDF_FAILED", "生成 PDF 报告失败", ex);
        }
    }

    private List<FactEntry> readFacts(String basisJson) {
        List<FactEntry> list = new ArrayList<>();
        if (basisJson == null || basisJson.isBlank()) {
            return list;
        }
        try {
            JsonNode root = objectMapper.readTree(basisJson);
            JsonNode facts = root.path("facts");
            if (facts.isArray()) {
                for (JsonNode n : facts) {
                    list.add(new FactEntry(n.path("factId").asText(""), n.path("statement").asText("")));
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private static void wrapIntoLines(String text, int maxChars, List<String> out) {
        if (text == null || text.isEmpty()) {
            out.add("");
            return;
        }
        String sanitized = text.replace("\t", "  ");
        for (int start = 0; start < sanitized.length(); start += maxChars) {
            out.add(sanitized.substring(start, Math.min(sanitized.length(), start + maxChars)));
        }
    }

    private static void writeKvRow(Sheet sheet, int rowIdx, String k, String v) {
        Row r = sheet.createRow(rowIdx);
        r.createCell(0).setCellValue(k);
        r.createCell(1).setCellValue(v == null ? "" : v);
    }

    private record FactEntry(String factId, String statement) {}

    public record ExportedFile(byte[] content, String contentType, String filename) {}
}
