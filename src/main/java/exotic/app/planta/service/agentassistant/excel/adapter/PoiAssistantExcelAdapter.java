package exotic.app.planta.service.agentassistant.excel.adapter;

import exotic.app.planta.service.agentassistant.excel.AssistantExcelPort;
import exotic.app.planta.service.agentassistant.excel.AssistantExcelTypes.SheetData;
import exotic.app.planta.service.agentassistant.excel.AssistantExcelTypes.WorkbookData;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static exotic.app.planta.service.agentassistant.excel.AssistantExcelTypes.MAX_COLUMNS;
import static exotic.app.planta.service.agentassistant.excel.AssistantExcelTypes.MAX_EXPORT_ROWS;
import static exotic.app.planta.service.agentassistant.excel.AssistantExcelTypes.MAX_INPUT_ROWS;
import static exotic.app.planta.service.agentassistant.excel.AssistantExcelTypes.MAX_UPLOAD_BYTES;

/** Bounded POI adapter. Library state and spreadsheet types do not escape this package. */
@Component
public final class PoiAssistantExcelAdapter implements AssistantExcelPort {
    private static final int MAX_SHEETS = 5;
    private static final int MAX_INPUT_CELLS = 100_000;
    private static final int MAX_INPUT_CELL_CHARS = 512;
    private static final int MAX_EXPORT_CELL_CHARS = 32_767;
    private static final long MAX_ZIP_BYTES = 20L * 1024 * 1024;
    private static final long MAX_ZIP_ENTRY_BYTES = 10L * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 1_000;
    private static final String WORKBOOK_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml";

    @Override
    public WorkbookData read(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes((int) MAX_UPLOAD_BYTES + 1);
        if (bytes.length == 0) throw invalid("El archivo está vacío.");
        if (bytes.length > MAX_UPLOAD_BYTES) throw invalid("El archivo supera el máximo de 2 MiB.");
        validateArchive(bytes);
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            if (workbook.getNumberOfSheets() < 1 || workbook.getNumberOfSheets() > MAX_SHEETS)
                throw invalid("El archivo debe contener entre 1 y 5 hojas.");
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            List<SheetData> sheets = new ArrayList<>();
            int totalRows = 0;
            int totalCells = 0;
            for (int index = 0; index < workbook.getNumberOfSheets(); index++) {
                checkInterrupted();
                Sheet sheet = workbook.getSheetAt(index);
                if (sheet.getLastRowNum() > MAX_INPUT_ROWS)
                    throw invalid("Las hojas no pueden extenderse más allá de 5.000 filas de datos.");
                int width = 0;
                for (Row row : sheet) {
                    width = Math.max(width, row.getLastCellNum());
                    if (width > MAX_COLUMNS) throw invalid("El archivo supera el máximo de 50 columnas por hoja.");
                }
                if (width == 0) {
                    sheets.add(new SheetData(index, sheet.getSheetName(), List.of(), List.of(), List.of()));
                    continue;
                }
                int dataRows = sheet.getLastRowNum();
                totalRows += dataRows;
                long sheetCells = (long) (dataRows + 1) * width;
                if (totalRows > MAX_INPUT_ROWS || sheetCells > MAX_INPUT_CELLS - totalCells)
                    throw invalid("El archivo supera el máximo de 5.000 filas o 100.000 celdas en total.");
                totalCells += (int) sheetCells;
                List<String> firstRow = cells(sheet.getRow(0), width, formatter);
                List<String> headers = new ArrayList<>();
                for (int column = 0; column < width; column++) {
                    String value = firstRow.get(column).strip();
                    headers.add(value.isBlank() ? "Columna " + (column + 1) : value);
                }
                List<List<String>> rows = new ArrayList<>();
                for (int row = 1; row <= dataRows; row++) {
                    checkInterrupted();
                    rows.add(cells(sheet.getRow(row), width, formatter));
                }
                sheets.add(new SheetData(index, sheet.getSheetName(), headers, rows, firstRow));
            }
            return new WorkbookData(sheets);
        } catch (InvalidSpreadsheetException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IOException("No se pudo leer un libro XLSX válido.", ex);
        }
    }

    private List<String> cells(Row row, int width, DataFormatter formatter) throws IOException {
        List<String> values = new ArrayList<>(width);
        for (int column = 0; column < width; column++) {
            Cell cell = row == null ? null : row.getCell(column, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
            if (cell != null && cell.getCellType() == CellType.FORMULA)
                throw invalid("El archivo contiene fórmulas. Para usarlo como lista, guarda sus valores antes de adjuntarlo.");
            if (cell != null && cell.getCellType() == CellType.ERROR)
                throw invalid("El archivo contiene celdas con errores. Corrígelas antes de adjuntarlo.");
            String value = cell == null ? "" : formatter.formatCellValue(cell);
            if (value.length() > MAX_INPUT_CELL_CHARS)
                throw invalid("Una celda supera el máximo de 512 caracteres para criterios de búsqueda.");
            values.add(value);
        }
        return values;
    }

    private void validateArchive(byte[] bytes) throws IOException {
        Set<String> names = new HashSet<>();
        long totalBytes = 0;
        int entries = 0;
        boolean workbookType = false;
        try (ZipInputStream archive = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            byte[] buffer = new byte[8_192];
            while ((entry = archive.getNextEntry()) != null) {
                checkInterrupted();
                if (++entries > MAX_ZIP_ENTRIES) throw invalid("El XLSX contiene demasiados componentes internos.");
                String name = entry.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                List<String> segments = List.of(name.split("/", -1));
                if (name.isEmpty() || name.startsWith("/") || name.contains("\\") || name.contains(":")
                        || name.contains("//") || segments.contains(".") || segments.contains("..") || !names.add(lower))
                    throw invalid("El XLSX contiene componentes internos duplicados o no válidos.");
                if (lower.contains("vbaproject") || lower.startsWith("xl/externallinks/"))
                    throw invalid("No se admiten libros con macros o vínculos externos.");
                boolean inspectXml = lower.endsWith(".xml") || lower.endsWith(".rels");
                ByteArrayOutputStream xml = inspectXml ? new ByteArrayOutputStream() : null;
                long entryBytes = 0;
                int count;
                while ((count = archive.read(buffer)) != -1) {
                    checkInterrupted();
                    entryBytes += count;
                    totalBytes += count;
                    if (entryBytes > MAX_ZIP_ENTRY_BYTES || totalBytes > MAX_ZIP_BYTES)
                        throw invalid("El contenido descomprimido del XLSX supera el límite permitido.");
                    if (xml != null) xml.write(buffer, 0, count);
                }
                if (xml != null) {
                    boolean declaredWorkbook = validateXml(xml.toByteArray(), lower);
                    if (lower.equals("[content_types].xml")) workbookType = declaredWorkbook;
                }
                archive.closeEntry();
            }
        } catch (InvalidSpreadsheetException ex) {
            throw ex;
        } catch (IOException | IllegalArgumentException ex) {
            if (Thread.currentThread().isInterrupted() && ex instanceof IOException io) throw io;
            throw invalid("El archivo no es un XLSX válido o está cifrado.");
        }
        if (!names.contains("[content_types].xml") || !names.contains("xl/workbook.xml") || !workbookType)
            throw invalid("Solo se admiten libros XLSX sin macros ni cifrado.");
    }

    private boolean validateXml(byte[] xml, String name) throws IOException {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
        factory.setXMLResolver((publicId, systemId, baseUri, namespace) -> {
            throw new XMLStreamException("External XML resources are disabled");
        });
        XMLStreamReader reader = null;
        boolean workbookType = false;
        int depth = 0;
        int elements = 0;
        try {
            reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
            while (reader.hasNext()) {
                checkInterrupted();
                int event = reader.next();
                if (event == XMLStreamConstants.DTD || event == XMLStreamConstants.ENTITY_REFERENCE)
                    throw invalid("El XLSX contiene definiciones XML no admitidas.");
                if (event == XMLStreamConstants.START_ELEMENT) {
                    if (++depth > 64 || ++elements > 500_000)
                        throw invalid("La estructura interna del XLSX supera el límite permitido.");
                    for (int i = 0; i < reader.getAttributeCount(); i++) {
                        String attribute = reader.getAttributeLocalName(i);
                        String value = reader.getAttributeValue(i);
                        if (name.endsWith(".rels") && attribute.equals("TargetMode") && value.equalsIgnoreCase("External"))
                            throw invalid("No se admiten libros con vínculos externos.");
                        if (name.equals("[content_types].xml") && attribute.equals("ContentType")) {
                            String lower = value.toLowerCase(Locale.ROOT);
                            if (lower.contains("macroenabled") || lower.contains("vba"))
                                throw invalid("No se admiten libros con macros.");
                            if (value.equals(WORKBOOK_CONTENT_TYPE)) workbookType = true;
                        }
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    depth--;
                }
            }
            return workbookType;
        } catch (XMLStreamException ex) {
            throw invalid("El XLSX contiene XML no válido o recursos externos no admitidos.");
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (XMLStreamException ignored) { /* Byte-array source only. */ }
            }
        }
    }

    @Override
    public long write(OutputStream output, TableSource source, Map<String, String> metadata) throws Exception {
        SXSSFWorkbook workbook = new SXSSFWorkbook(100);
        workbook.setCompressTempFiles(true);
        try (workbook) {
            Sheet result = workbook.createSheet("Resultados");
            CellStyle headerStyle = workbook.createCellStyle();
            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerStyle.setFont(headerFont);
            long[] count = {0};
            int[] width = {0};
            source.read(new TableSink() {
                @Override
                public void columns(List<String> columns) throws IOException {
                    if (width[0] != 0 || columns.isEmpty() || columns.size() > MAX_COLUMNS)
                        throw new IOException("La consulta devolvió una estructura de columnas no válida.");
                    width[0] = columns.size();
                    Row header = result.createRow(0);
                    for (int i = 0; i < columns.size(); i++) {
                        writeText(header.createCell(i), columns.get(i));
                        header.getCell(i).setCellStyle(headerStyle);
                        result.setColumnWidth(i, 24 * 256);
                    }
                    result.createFreezePane(0, 1);
                }

                @Override
                public void row(List<Object> values) throws IOException {
                    checkInterrupted();
                    if (width[0] == 0 || values.size() != width[0])
                        throw new IOException("La consulta devolvió una fila incompatible con sus columnas.");
                    if (count[0] >= MAX_EXPORT_ROWS)
                        throw invalid("El resultado supera el máximo de 50.000 filas. Refina la búsqueda.");
                    Row row = result.createRow((int) ++count[0]);
                    for (int i = 0; i < values.size(); i++) writeCell(row.createCell(i), values.get(i));
                }
            });
            if (width[0] == 0) throw new IOException("La consulta no definió las columnas del resultado.");
            Sheet origin = workbook.createSheet("Procedencia");
            origin.setColumnWidth(0, 28 * 256);
            origin.setColumnWidth(1, 60 * 256);
            int rowIndex = 0;
            for (Map.Entry<String, String> entry : metadata.entrySet()) {
                if (rowIndex >= 100) throw new IOException("Demasiados metadatos de exportación.");
                Row row = origin.createRow(rowIndex++);
                writeText(row.createCell(0), entry.getKey());
                row.getCell(0).setCellStyle(headerStyle);
                writeText(row.createCell(1), entry.getValue());
            }
            Row total = origin.createRow(rowIndex);
            writeText(total.createCell(0), "Filas exportadas");
            total.createCell(1).setCellValue(count[0]);
            workbook.write(output);
            output.flush();
            return count[0];
        } finally {
            workbook.dispose();
        }
    }

    private void writeCell(Cell cell, Object value) throws IOException {
        if (value == null) return;
        if (value instanceof Boolean booleanValue) {
            cell.setCellValue(booleanValue);
        } else if (value instanceof Number number) {
            double numeric = number.doubleValue();
            if (!Double.isFinite(numeric)) {
                writeText(cell, value.toString());
                return;
            }
            BigDecimal decimal = number instanceof BigDecimal bigDecimal ? bigDecimal
                    : number instanceof BigInteger bigInteger ? new BigDecimal(bigInteger)
                    : new BigDecimal(number.toString());
            if (decimal.precision() > 15)
                writeText(cell, decimal.toPlainString());
            else cell.setCellValue(numeric);
        } else if (value instanceof java.sql.Timestamp timestamp) {
            writeText(cell, timestamp.toLocalDateTime().toString());
        } else if (value instanceof java.sql.Date date) {
            writeText(cell, date.toLocalDate().toString());
        } else if (value instanceof java.sql.Time time) {
            writeText(cell, time.toLocalTime().toString());
        } else if (value instanceof java.util.Date date) {
            writeText(cell, date.toInstant().toString());
        } else {
            writeText(cell, value.toString());
        }
    }

    private void writeText(Cell cell, String value) throws IOException {
        if (value == null) return;
        if (value.length() > MAX_EXPORT_CELL_CHARS)
            throw invalid("Una celda del resultado supera el máximo admitido por Excel.");
        cell.setCellValue(value);
    }

    private static void checkInterrupted() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("La operación Excel fue cancelada.");
    }

    private static InvalidSpreadsheetException invalid(String message) {
        return new InvalidSpreadsheetException(message);
    }
}
