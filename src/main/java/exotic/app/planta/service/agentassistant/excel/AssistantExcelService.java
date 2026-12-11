package exotic.app.planta.service.agentassistant.excel;

import static exotic.app.planta.service.agentassistant.excel.AssistantExcelTypes.*;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Excel submodule: owns temporary lists and artifacts, never authentication, SQL or business entities. */
public final class AssistantExcelService implements AutoCloseable {
    public static final Duration RETENTION = Duration.ofMinutes(20);
    public static final long MAX_EXPORT_BYTES = 25L * 1024 * 1024;
    private final AssistantExcelPort spreadsheets;
    private final Map<String, Attachment> attachments = new HashMap<>();
    private final Map<String, Export> exports = new HashMap<>();
    private final Set<Path> pendingDeletion = ConcurrentHashMap.newKeySet();
    private final Semaphore parsing = new Semaphore(1);
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(2), task -> { var t = new Thread(task, "assistant-excel-export"); t.setDaemon(true); return t; });
    private final ScheduledExecutorService janitor = Executors.newSingleThreadScheduledExecutor(task -> {
        var t = new Thread(task, "assistant-excel-expiration"); t.setDaemon(true); return t;
    });
    private volatile boolean closed;

    public AssistantExcelService(AssistantExcelPort spreadsheets) {
        this.spreadsheets = Objects.requireNonNull(spreadsheets);
        janitor.scheduleWithFixedDelay(this::expire, 1, 1, TimeUnit.MINUTES);
    }

    public AttachmentView upload(Owner owner, String name, long size, InputStream input) {
        if (closed) throw failure(503, "El módulo Excel no está disponible.");
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".xlsx"))
            throw failure(422, "Adjunta un archivo .xlsx.");
        if (size <= 0 || size > MAX_UPLOAD_BYTES) throw failure(413, "El archivo debe ocupar como máximo 2 MiB.");
        synchronized (this) {
            expire();
            if (attachments.size() >= 4 || attachments.values().stream().filter(a -> a.owner.equals(owner)).count() >= 2)
                throw failure(429, "Retira un adjunto anterior antes de subir otro.");
        }
        if (!parsing.tryAcquire()) throw failure(429, "Hay otro archivo procesándose. Intenta de nuevo.");
        try {
            WorkbookData book = spreadsheets.read(input);
            String safeName = name.replaceAll("[\\\\/\\r\\n]", "_");
            if (safeName.length() > 120) safeName = safeName.substring(safeName.length() - 120);
            Attachment attachment = new Attachment(UUID.randomUUID().toString(), owner, safeName, book, Instant.now().plus(RETENTION));
            synchronized (this) {
                if (closed) throw failure(503, "El módulo Excel se cerró durante la carga.");
                expire();
                if (attachments.size() >= 4 || attachments.values().stream().filter(a -> a.owner.equals(owner)).count() >= 2)
                    throw failure(429, "Retira un adjunto anterior antes de subir otro.");
                attachments.put(attachment.id, attachment);
            }
            return attachment.view();
        } catch (AssistantExcelPort.InvalidSpreadsheetException ex) {
            throw failure(422, ex.getMessage());
        } catch (IOException ex) {
            throw failure(422, "No se pudo leer el XLSX. Comprueba su formato y límites.");
        } finally { parsing.release(); }
    }

    public synchronized void requireAttachment(Owner owner, String id) { attachment(owner, id); }
    public synchronized Instant attachmentExpiration(Owner owner, String id) { return attachment(owner, id).expiresAt; }

    public synchronized SelectedList select(Owner owner, LookupRequest request) {
        if (request == null) throw failure(422, "Selecciona un adjunto y una columna.");
        Attachment attachment = attachment(owner, request.attachmentId());
        SheetData sheet = attachment.book.sheets().stream().filter(s -> s.index() == request.sheetIndex()).findFirst()
                .orElseThrow(() -> failure(422, "La hoja seleccionada no existe."));
        if (request.columnIndex() < 0 || request.columnIndex() >= sheet.headers().size())
            throw failure(422, "Selecciona una columna válida.");
        List<List<String>> rows = new ArrayList<>();
        if (request.includeFirstRow()) rows.add(sheet.firstRow());
        rows.addAll(sheet.rows());
        if (rows.size() > MAX_INPUT_ROWS) throw failure(422, "La selección supera 5.000 filas. Reduce la lista o indica si la primera fila es encabezado.");
        Set<String> values = new LinkedHashSet<>();
        int empty = 0, duplicates = 0;
        for (List<String> row : rows) {
            String value = request.columnIndex() < row.size() ? row.get(request.columnIndex()).strip() : "";
            if (value.isEmpty()) { empty++; continue; }
            if (value.length() > 512) throw failure(422, "Un criterio supera 512 caracteres. Usa una columna de códigos o nombres.");
            if (!values.add(value)) duplicates++;
        }
        if (values.isEmpty()) throw failure(422, "La columna seleccionada no contiene criterios. No se ejecutó una búsqueda sin filtro.");
        if (values.size() > MAX_INPUT_ROWS) throw failure(422, "La lista supera 5.000 criterios distintos.");
        return new SelectedList(List.copyOf(values), rows.size(), empty, duplicates);
    }

    public synchronized void removeAttachment(Owner owner, String id) {
        attachment(owner, id);
        attachments.remove(id);
        exports.values().stream().filter(e -> e.owner.equals(owner) && id.equals(e.attachmentId)).forEach(Export::cancel);
    }

    public synchronized ExportView startExport(Owner owner, String operationId, String table, String attachmentId,
                                               Map<String, String> metadata, AssistantExcelPort.TableSource source, Runnable authorize) {
        expire();
        if (closed) throw failure(503, "El módulo Excel no está disponible.");
        if (attachmentId != null) attachment(owner, attachmentId);
        for (Export existing : exports.values())
            if (existing.owner.equals(owner) && existing.operationId.equals(operationId)
                    && !Set.of("FAILED", "CANCELLED", "EXPIRED").contains(existing.state)) return existing.view();
        if (exports.size() >= 12 || exports.values().stream().anyMatch(e -> e.owner.equals(owner) && e.pending()))
            throw failure(429, "Ya hay una exportación en curso o se alcanzó el límite temporal.");
        Export export = new Export(owner, operationId, table, attachmentId);
        exports.put(export.id, export);
        try { export.future = worker.submit(() -> generate(export, metadata, source, authorize)); }
        catch (RejectedExecutionException ex) { exports.remove(export.id); throw failure(429, "La cola de exportación está ocupada. Intenta más tarde."); }
        return export.view();
    }

    private void generate(Export export, Map<String, String> metadata, AssistantExcelPort.TableSource source, Runnable authorize) {
        Path directory = null;
        try {
            synchronized (this) { check(export); export.state = "RUNNING"; export.message = "Consultando y preparando el Excel completo…"; }
            authorize.run();
            directory = Files.createTempDirectory("exotic-assistant-excel-");
            Path file = directory.resolve("resultado.xlsx");
            long rows;
            try (OutputStream output = new LimitedOutputStream(Files.newOutputStream(file), MAX_EXPORT_BYTES)) {
                rows = spreadsheets.write(output, sink -> source.read(new AssistantExcelPort.TableSink() {
                    private int count;
                    private long nextAuthorization;
                    @Override public void columns(List<String> columns) throws Exception { authorize.run(); checkCurrent(export); sink.columns(columns); }
                    @Override public void row(List<Object> row) throws Exception {
                        checkCurrent(export);
                        if ((count++ % 100) == 0 && System.nanoTime() >= nextAuthorization) {
                            authorize.run(); nextAuthorization = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
                        }
                        if (count > MAX_EXPORT_ROWS) throw failure(422, "La consulta supera 50.000 filas. Reduce el alcance para obtener un archivo completo.");
                        sink.row(row);
                    }
                }), metadata);
            }
            authorize.run();
            synchronized (this) {
                check(export);
                if (export.attachmentId != null) attachment(export.owner, export.attachmentId);
                export.file = file;
                export.rowCount = rows;
                export.state = "READY";
                export.message = "Excel completo listo. " + metadata.getOrDefault("Alcance", "")
                        + ". Refleja los datos al ejecutar la exportación.";
                directory = null;
            }
        } catch (Exception ex) {
            synchronized (this) {
                if (export.pending()) {
                    export.state = "FAILED";
                    export.message = ex instanceof ExcelFailure ? ex.getMessage()
                            : "No se pudo completar la exportación. Revisa permisos y reduce el alcance. No hay un archivo parcial disponible.";
                }
            }
        } finally { deleteDirectory(directory); }
    }

    public synchronized ExportView export(Owner owner, String id) { return ownedExport(owner, id).view(); }
    public synchronized String exportTable(Owner owner, String id) { return ownedExport(owner, id).table; }
    public synchronized void cancelExport(Owner owner, String id) { ownedExport(owner, id).cancel(); }
    public synchronized long exportSize(Owner owner, String id) throws IOException {
        Export export = ownedExport(owner, id);
        if (!"READY".equals(export.state) || export.file == null) throw failure(409, "El Excel todavía no está disponible.");
        return Files.size(export.file);
    }

    public void download(Owner owner, String id, OutputStream output, Runnable authorize) throws IOException {
        Path file;
        synchronized (this) {
            Export export = ownedExport(owner, id);
            if (!"READY".equals(export.state) || export.file == null) throw failure(409, "El Excel todavía no está disponible.");
            if (export.attachmentId != null) attachment(owner, export.attachmentId);
            file = export.file;
        }
        authorize.run();
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            long nextCheck = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (System.nanoTime() >= nextCheck) { authorize.run(); nextCheck = System.nanoTime() + TimeUnit.SECONDS.toNanos(1); }
                synchronized (this) { check(ownedExport(owner, id)); }
                output.write(buffer, 0, read);
            }
        } finally { List.copyOf(pendingDeletion).forEach(this::deleteDirectory); }
    }

    private synchronized void checkCurrent(Export export) { check(export); }
    private void check(Export export) {
        if (closed || Thread.currentThread().isInterrupted() || !Instant.now().isBefore(export.expiresAt)
                || Set.of("CANCELLED", "EXPIRED", "FAILED").contains(export.state)) throw failure(410, "La exportación fue cancelada o caducó.");
    }
    private Attachment attachment(Owner owner, String id) {
        Attachment attachment = attachments.get(id);
        if (attachment == null || !attachment.owner.equals(owner)) throw failure(404, "No se encontró el adjunto de esta sesión.");
        if (!Instant.now().isBefore(attachment.expiresAt)) { attachments.remove(id); throw failure(410, "El adjunto caducó. Vuelve a subirlo."); }
        return attachment;
    }
    private Export ownedExport(Owner owner, String id) {
        Export export = exports.get(id);
        if (export == null || !export.owner.equals(owner)) throw failure(404, "No se encontró la exportación de esta sesión.");
        if (!Instant.now().isBefore(export.expiresAt)) { export.cancel(); export.state = "EXPIRED"; throw failure(410, "La exportación caducó."); }
        return export;
    }
    private synchronized void expire() {
        Instant now = Instant.now();
        attachments.values().removeIf(a -> !now.isBefore(a.expiresAt));
        exports.values().stream().filter(e -> e.attachmentId != null && !attachments.containsKey(e.attachmentId)
                && !Set.of("EXPIRED", "CANCELLED", "FAILED").contains(e.state)).forEach(e -> {
                    e.cancel(); e.state = "EXPIRED"; e.message = "El adjunto de esta exportación caducó.";
                });
        exports.values().removeIf(e -> { if (now.isBefore(e.expiresAt)) return false; e.cancel(); return true; });
        List.copyOf(pendingDeletion).forEach(this::deleteDirectory);
    }
    public synchronized void clear() { attachments.clear(); exports.values().forEach(Export::cancel); exports.clear(); }
    @Override public void close() { closed = true; clear(); worker.shutdownNow(); janitor.shutdownNow(); }
    private void deleteDirectory(Path directory) {
        if (directory == null) return;
        try {
            Files.deleteIfExists(directory.resolve("resultado.xlsx")); Files.deleteIfExists(directory);
            pendingDeletion.remove(directory);
        } catch (IOException ignored) { pendingDeletion.add(directory); }
    }
    private static ExcelFailure failure(int status, String message) { return new ExcelFailure(status, message); }
    public static final class ExcelFailure extends RuntimeException {
        private final int status;
        public ExcelFailure(int status, String message) { super(message); this.status = status; }
        public int status() { return status; }
    }
    private record Attachment(String id, Owner owner, String name, WorkbookData book, Instant expiresAt) {
        AttachmentView view() {
            return new AttachmentView(id, name, expiresAt, book.sheets().stream().map(s -> new SheetView(s.index(), s.name(),
                    s.headers(), s.rows().size(), s.rows().stream().limit(5).toList(), s.firstRow())).toList(),
                    book.sheets().stream().mapToInt(s -> s.rows().size()).sum());
        }
    }
    private final class Export {
        final String id = UUID.randomUUID().toString();
        final Owner owner;
        final String operationId, table, attachmentId;
        final Instant createdAt = Instant.now(), expiresAt = createdAt.plus(RETENTION);
        String state = "QUEUED", message = "Exportación en espera.";
        long rowCount;
        Path file;
        Future<?> future;
        Export(Owner owner, String operationId, String table, String attachmentId) { this.owner = owner; this.operationId = operationId; this.table = table; this.attachmentId = attachmentId; }
        boolean pending() { return Set.of("QUEUED", "RUNNING").contains(state); }
        ExportView view() { return new ExportView(id, state, message, rowCount, createdAt, expiresAt, "consulta-exotic.xlsx"); }
        void cancel() { state = "CANCELLED"; message = "Exportación cancelada."; if (future != null) future.cancel(true); worker.purge(); if (file != null) { deleteDirectory(file.getParent()); file = null; } }
    }
    private static final class LimitedOutputStream extends FilterOutputStream {
        private final long limit;
        private long bytes;
        LimitedOutputStream(OutputStream output, long limit) { super(output); this.limit = limit; }
        @Override public void write(int value) throws IOException { reserve(1); out.write(value); }
        @Override public void write(byte[] data, int offset, int length) throws IOException { reserve(length); out.write(data, offset, length); }
        private void reserve(int length) {
            if (Thread.currentThread().isInterrupted()) throw failure(410, "La exportación fue cancelada.");
            bytes += length;
            if (bytes > limit) throw failure(422, "El archivo supera 25 MiB. Reduce el alcance de la consulta.");
        }
    }
}
