package exotic.app.planta.service.agentassistant.excel;

import java.time.Instant;
import java.util.List;

/** Spreadsheet contracts owned by the assistant; no transport, persistence or library types. */
public final class AssistantExcelTypes {
    public static final long MAX_UPLOAD_BYTES = 2L * 1024 * 1024;
    public static final int MAX_INPUT_ROWS = 5_000;
    public static final int MAX_COLUMNS = 50;
    public static final int MAX_EXPORT_ROWS = 50_000;

    private AssistantExcelTypes() { }

    public record Owner(String userId, String sessionId) {
        public Owner {
            if (userId == null || userId.isBlank() || sessionId == null || sessionId.isBlank())
                throw new IllegalArgumentException("An authenticated owner and session are required");
        }
    }

    public record SheetData(int index, String name, List<String> headers,
                            List<List<String>> rows, List<String> firstRow) {
        public SheetData {
            headers = List.copyOf(headers);
            rows = copyRows(rows);
            firstRow = List.copyOf(firstRow);
        }
    }

    public record WorkbookData(List<SheetData> sheets) {
        public WorkbookData { sheets = List.copyOf(sheets); }
    }

    public record SheetView(int index, String name, List<String> headers, int rowCount,
                            List<List<String>> preview, List<String> firstRow) {
        public SheetView {
            headers = List.copyOf(headers);
            preview = copyRows(preview);
            firstRow = List.copyOf(firstRow);
        }
    }

    public record AttachmentView(String id, String name, Instant expiresAt,
                                 List<SheetView> sheets, int totalRows) {
        public AttachmentView { sheets = List.copyOf(sheets); }
    }

    public record LookupRequest(String attachmentId, int sheetIndex, int columnIndex,
                                String table, String field, boolean includeFirstRow) { }

    public record SelectedList(List<String> values, int inputRows, int emptyRows, int duplicateRows) {
        public SelectedList { values = List.copyOf(values); }
    }

    public record ExportView(String id, String state, String message, long rowCount,
                             Instant createdAt, Instant expiresAt, String fileName) { }

    public record Capability(String table, String label, List<String> fields) {
        public Capability { fields = List.copyOf(fields); }
    }

    public record Capabilities(List<Capability> tables, long maxUploadBytes,
                               int maxInputRows, int maxExportRows) {
        public Capabilities { tables = List.copyOf(tables); }
    }

    private static List<List<String>> copyRows(List<List<String>> rows) {
        return rows.stream().map(List::copyOf).toList();
    }
}
