package exotic.app.planta.service.agentassistant.excel;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;

import exotic.app.planta.service.agentassistant.excel.AssistantExcelTypes.WorkbookData;

/** Converts spreadsheet bytes and assistant data without choosing permissions or executing queries. */
public interface AssistantExcelPort {
    WorkbookData read(InputStream input) throws IOException;

    long write(OutputStream output, TableSource source, Map<String, String> metadata) throws Exception;

    @FunctionalInterface
    interface TableSource {
        void read(TableSink sink) throws Exception;
    }

    interface TableSink {
        /** Exactly once, before any rows; required even for an empty result. */
        void columns(List<String> columns) throws Exception;

        /** Values may be null. Strings remain text, never spreadsheet formulas. */
        void row(List<Object> row) throws Exception;
    }

    /** Controlled validation message safe for the UI; parser/IO errors must be sanitized by the host. */
    final class InvalidSpreadsheetException extends IOException {
        public InvalidSpreadsheetException(String message) { super(message); }
    }
}
