package io.github.chipsking.talentforecast.data.infrastructure.excel;

import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.eventusermodel.XSSFSheetXMLHandler;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFComment;
import org.springframework.stereotype.Component;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 基于 Apache POI SAX 与 CSV 流式读取器：每 500 行分批回调，避免万行以上 Excel 占用全量 DOM 内存。
 */
@Component
public class PoiSaxWorkbookReader {

    public static final int STREAM_BATCH_SIZE = 500;

    public int streamXlsx(InputStream inputStream, String fileTag, Consumer<List<RawRow>> batchConsumer) throws Exception {
        int totalRows = 0;
        try (OPCPackage pkg = OPCPackage.open(inputStream)) {
            ReadOnlySharedStringsTable strings = new ReadOnlySharedStringsTable(pkg);
            XSSFReader reader = new XSSFReader(pkg);
            StylesTable styles = reader.getStylesTable();
            XSSFReader.SheetIterator sheets = (XSSFReader.SheetIterator) reader.getSheetsData();

            while (sheets.hasNext()) {
                try (InputStream sheetStream = sheets.next()) {
                    String sheetName = sheets.getSheetName();
                    SheetBatchHandler sheetHandler = new SheetBatchHandler(fileTag, sheetName, batchConsumer);
                    XMLReader parser = XMLHelper.newXMLReader();
                    XSSFSheetXMLHandler xmlHandler = new XSSFSheetXMLHandler(
                            styles,
                            null,
                            strings,
                            sheetHandler,
                            new IsoDateDataFormatter(),
                            false
                    );
                    parser.setContentHandler(xmlHandler);
                    parser.parse(new InputSource(sheetStream));
                    sheetHandler.flushRemaining();
                    totalRows += sheetHandler.getEmittedCount();
                }
            }
        }
        return totalRows;
    }

    public int streamCsv(InputStream inputStream, String fileTag, Consumer<List<RawRow>> batchConsumer) throws Exception {
        int emitted = 0;
        List<RawRow> buffer = new ArrayList<>(STREAM_BATCH_SIZE);
        List<String> headers = null;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String line;
            int rowNum = 0;
            while ((line = br.readLine()) != null) {
                rowNum++;
                if (rowNum == 1 && line.startsWith("\uFEFF")) {
                    line = line.substring(1);
                }
                List<String> cols = splitCsvLine(line);
                if (headers == null) {
                    headers = cols;
                    continue;
                }
                Map<String, String> rowMap = new LinkedHashMap<>();
                boolean hasContent = false;
                for (int i = 0; i < headers.size(); i++) {
                    String h = headers.get(i).trim();
                    String val = i < cols.size() ? cols.get(i).trim() : "";
                    if (!h.isEmpty()) {
                        rowMap.put(h, val);
                        if (!val.isEmpty()) {
                            hasContent = true;
                        }
                    }
                }
                if (hasContent) {
                    buffer.add(new RawRow(fileTag + "#csv:" + rowNum, rowMap));
                    emitted++;
                    if (buffer.size() >= STREAM_BATCH_SIZE) {
                        batchConsumer.accept(List.copyOf(buffer));
                        buffer.clear();
                    }
                }
            }
        }
        if (!buffer.isEmpty()) {
            batchConsumer.accept(List.copyOf(buffer));
            buffer.clear();
        }
        return emitted;
    }

    private static List<String> splitCsvLine(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (inQuotes) {
                if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    sb.append('"');
                    i++;
                } else if (ch == '"') {
                    inQuotes = false;
                } else {
                    sb.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    cells.add(sb.toString());
                    sb.setLength(0);
                } else {
                    sb.append(ch);
                }
            }
        }
        cells.add(sb.toString());
        return cells;
    }

    private static class SheetBatchHandler implements XSSFSheetXMLHandler.SheetContentsHandler {
        private final String fileTag;
        private final String sheetName;
        private final Consumer<List<RawRow>> batchConsumer;
        private final List<RawRow> buffer = new ArrayList<>(STREAM_BATCH_SIZE);
        private final Map<Integer, String> headerIndexMap = new LinkedHashMap<>();
        private final Map<Integer, String> currentRowCells = new LinkedHashMap<>();
        private int currentRowNum = -1;
        private boolean headerParsed = false;
        private int emittedCount = 0;

        SheetBatchHandler(String fileTag, String sheetName, Consumer<List<RawRow>> batchConsumer) {
            this.fileTag = fileTag;
            this.sheetName = sheetName;
            this.batchConsumer = batchConsumer;
        }

        @Override
        public void startRow(int rowNum) {
            this.currentRowNum = rowNum;
            this.currentRowCells.clear();
        }

        @Override
        public void cell(String cellReference, String formattedValue, XSSFComment comment) {
            if (cellReference == null || formattedValue == null) {
                return;
            }
            int colIndex = new CellReference(cellReference).getCol();
            currentRowCells.put(colIndex, formattedValue.trim());
        }

        @Override
        public void endRow(int rowNum) {
            if (currentRowCells.isEmpty()) {
                return;
            }
            if (!headerParsed) {
                currentRowCells.forEach((colIdx, val) -> {
                    if (!val.isBlank()) {
                        headerIndexMap.put(colIdx, val);
                    }
                });
                if (!headerIndexMap.isEmpty()) {
                    headerParsed = true;
                }
                return;
            }

            Map<String, String> rowMap = new LinkedHashMap<>();
            boolean hasAnyData = false;
            for (Map.Entry<Integer, String> entry : headerIndexMap.entrySet()) {
                String header = entry.getValue();
                String val = currentRowCells.getOrDefault(entry.getKey(), "");
                rowMap.put(header, val);
                if (!val.isBlank()) {
                    hasAnyData = true;
                }
            }
            if (!hasAnyData) {
                return;
            }
            String originRef = fileTag + "#" + sheetName + ":row" + (currentRowNum + 1);
            buffer.add(new RawRow(originRef, rowMap));
            emittedCount++;
            if (buffer.size() >= STREAM_BATCH_SIZE) {
                batchConsumer.accept(List.copyOf(buffer));
                buffer.clear();
            }
        }

        void flushRemaining() {
            if (!buffer.isEmpty()) {
                batchConsumer.accept(List.copyOf(buffer));
                buffer.clear();
            }
        }

        int getEmittedCount() {
            return emittedCount;
        }
    }

    private static class IsoDateDataFormatter extends DataFormatter {
        private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE;
        private static final DateTimeFormatter ISO_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        IsoDateDataFormatter() {
            super(Locale.CHINA, false);
        }

        @Override
        public String formatRawCellContents(double value, int formatIndex, String formatString, boolean use1904Windowing) {
            if (DateUtil.isADateFormat(formatIndex, formatString) && DateUtil.isValidExcelDate(value)) {
                LocalDateTime dt = DateUtil.getLocalDateTime(value, use1904Windowing);
                if (dt != null) {
                    if (dt.getHour() == 0 && dt.getMinute() == 0 && dt.getSecond() == 0) {
                        return dt.toLocalDate().format(ISO_DATE);
                    }
                    return dt.format(ISO_DATE_TIME);
                }
            }
            return super.formatRawCellContents(value, formatIndex, formatString, use1904Windowing);
        }
    }

    public record RawRow(String originRef, Map<String, String> fields) {
    }
}
