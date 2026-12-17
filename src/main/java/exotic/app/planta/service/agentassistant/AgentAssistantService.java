package exotic.app.planta.service.agentassistant;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import exotic.app.planta.model.users.ModuloSistema;
import exotic.app.planta.model.users.User;
import exotic.app.planta.model.users.UserAccessEvaluator;
import exotic.app.planta.repo.agentassistant.AgentAssistantQueryRepository;
import exotic.app.planta.repo.agentassistant.AgentAssistantQueryRepository.QueryResult;
import exotic.app.planta.service.commons.BackupTotalExportService;
import exotic.app.planta.service.commons.DatabaseImportMaintenanceService;
import exotic.app.planta.service.users.AgentAssistantAccessService;
import exotic.app.planta.security.JwtTokenProvider;
import exotic.app.planta.service.agentassistant.excel.AssistantExcelService;
import exotic.app.planta.service.agentassistant.excel.AssistantExcelTypes.*;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Owns authorization, proposals and execution. The provider never receives database tools. */
@Service
@RequiredArgsConstructor
public class AgentAssistantService {
    public static final String READ_ONLY_MESSAGE = "Las operaciones de escritura todavía no están soportadas. Puedo ayudarte con consultas de solo lectura.";
    public static final String OUT_OF_SCOPE_MESSAGE = AgentAssistantContext.OUT_OF_SCOPE_MESSAGE;
    private static final Duration PROPOSAL_TTL = Duration.ofMinutes(10);
    private static final Duration OPERATION_TTL = Duration.ofMinutes(20);
    private final AgentAssistantAccessService access;
    private final Optional<AssistantAiGateway> gateway;
    private final AgentAssistantQueryRepository queries;
    private final BackupTotalExportService backups;
    private final ObjectMapper mapper;
    private final AgentAssistantContext context;
    private final DatabaseImportMaintenanceService maintenance;
    private final AssistantExcelService excel;
    private final JwtTokenProvider tokens;
    private final Map<String, Proposal> proposals = new ConcurrentHashMap<>();
    private final Map<String, RunningOperation> operations = new ConcurrentHashMap<>();
    private volatile long connectionEpoch;
    private volatile String connectionId = UUID.randomUUID().toString();
    private String providerConnectionId;
    private final Set<Long> generating = ConcurrentHashMap.newKeySet();
    private final Semaphore generationSlots = new Semaphore(2, true);
    private final Semaphore inferenceTurn = new Semaphore(1, true);
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(4), runnable -> {
                Thread thread = new Thread(runnable, "agent-assistant-read");
                thread.setDaemon(true);
                return thread;
            });
    private final java.util.concurrent.ScheduledExecutorService expiration = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "agent-assistant-expiration"); thread.setDaemon(true); return thread;
    });

    @jakarta.annotation.PostConstruct
    void startExpiration() { expiration.scheduleWithFixedDelay(this::cleanup, 1, 1, TimeUnit.MINUTES); }

    public AssistantStatus status(Authentication authentication) {
        access.requireRead(authentication);
        boolean enabled = gateway.map(AssistantAiGateway::enabled).orElse(false);
        boolean available = false;
        if (enabled) {
            try { available = gateway.orElseThrow().available(); }
            catch (ResponseStatusException ex) { /* Provider details are not part of the public status. */ }
        }
        synchronizeConnection();
        AssistantAiGateway.Usage usage = new AssistantAiGateway.Usage(false, null);
        try { usage = gateway.map(AssistantAiGateway::usage).orElse(usage); }
        catch (ResponseStatusException ex) { available = false; }
        String message = available ? "El servicio de Asistente Exotic está disponible."
                : "El asistente no está disponible en este momento. Inténtalo más tarde.";
        if (usage.configured() && usage.remainingPercent() != null && usage.remainingPercent() <= 0)
            message = "Se agotó el cupo asignado al asistente. Contacta al administrador.";
        return new AssistantStatus(enabled, available, message, true, connectionId, usage);
    }

    private synchronized void invalidateConnection() {
        connectionEpoch++;
        connectionId = UUID.randomUUID().toString();
        proposals.clear();
        operations.values().forEach(RunningOperation::cancel);
        operations.values().removeIf(operation -> operation.proposal.attachmentId != null);
        excel.clear();
    }

    private synchronized void synchronizeConnection() {
        String current = gateway.map(AssistantAiGateway::connectionId).orElse(null);
        if (!java.util.Objects.equals(providerConnectionId, current)) {
            if (providerConnectionId != null) invalidateConnection();
            providerConnectionId = current;
        }
    }

    private long connectionEpoch() { synchronizeConnection(); return connectionEpoch; }

    public ChatResponse chat(Authentication authentication, ChatRequest request) {
        User actor = requireCatalog(authentication);
        requireEnabled();
        if (request == null || request.message() == null || request.message().isBlank() || request.message().length() > 2000)
            throw error(HttpStatus.BAD_REQUEST, "Escribe una pregunta de hasta 2000 caracteres.");
        List<AssistantAiGateway.Turn> turns = validateHistory(request.history());
        String message = request.message().trim();
        cleanup();
        if (!generating.add(actor.getId())) throw error(HttpStatus.TOO_MANY_REQUESTS, "Ya hay una pregunta en proceso para este usuario.");
        if (!generationSlots.tryAcquire()) {
            generating.remove(actor.getId());
            throw error(HttpStatus.TOO_MANY_REQUESTS, "El asistente está ocupado. Intenta de nuevo en unos instantes.");
        }
        boolean acquiredTurn = false;
        try {
            acquiredTurn = inferenceTurn.tryAcquire(30, TimeUnit.SECONDS);
            if (!acquiredTurn) throw error(HttpStatus.TOO_MANY_REQUESTS, "El asistente sigue ocupado. Conserva tu pregunta e intenta de nuevo.");
            User catalogActor = requireCatalog(authentication); // Access can change while this user waits in the queue.
            requireEnabled();
            long epoch = connectionEpoch();
            Owner excelOwner = owner(actor, authentication);
            SelectedList selected = null;
            ReadOnlyAssistantSql.LookupFilter lookup = null;
            Set<String> catalog = allowedTables(catalogActor);
            if (request.excel() != null) {
                if (request.excel().table() == null || request.excel().field() == null
                        || !ReadOnlyAssistantSql.lookupFields(request.excel().table()).contains(request.excel().field()))
                    throw error(HttpStatus.UNPROCESSABLE_ENTITY, "Selecciona un catálogo y campo de búsqueda válidos.");
                ensureExcelAccess(authentication, excelOwner, request.excel().table(), request.excel().attachmentId());
                selected = excel.select(excelOwner, request.excel());
                lookup = new ReadOnlyAssistantSql.LookupFilter(request.excel().table(), request.excel().field(), selected.values());
                catalog = Set.of(request.excel().table());
            }
            turns.add(new AssistantAiGateway.Turn("user", message));
            String response = generate(turns, catalog, lookup == null ? "" : "\nLISTA_EXCEL_APLICADA_POR_EL_SERVIDOR\n"
                    + "Consulta solo " + lookup.table() + "; el servidor filtra " + lookup.field()
                    + " por una lista de " + lookup.values().size() + " criterios, mediante coincidencia exacta. "
                    + "No inventes ni incluyas valores de la lista en SQL. El filtro ya se aplica antes de agrupar o contar.\n");
            User currentActor = requireCatalog(authentication); // Permission changes while waiting for OpenAI take effect here.
            if (epoch != connectionEpoch()) throw error(HttpStatus.CONFLICT, "El servicio cambió durante la respuesta. Solicita una nueva propuesta.");
            JsonNode answer;
            try (JsonParser parser = mapper.createParser(response)) {
                answer = mapper.readTree(parser);
                if (answer == null || !answer.isObject() || parser.nextToken() != null) throw new IllegalArgumentException();
            } catch (Exception ex) { throw error(HttpStatus.BAD_GATEWAY, "La IA devolvió una propuesta con formato no válido. No se ejecutó ninguna consulta."); }
            String kind = answer.path("kind").asText();
            if (kind.equals("out_of_scope")) return new ChatResponse(OUT_OF_SCOPE_MESSAGE, null);
            if (kind.equals("unsupported_write")) return new ChatResponse(READ_ONLY_MESSAGE, null);
            String explanation = answer.path("message").asText("");
            if (explanation.isBlank() || explanation.length() > 4000)
                throw error(HttpStatus.BAD_GATEWAY, "La respuesta de la IA no es válida. No se ejecutó ninguna consulta.");
            if (kind.equals("answer")) return new ChatResponse(explanation, null);
            if (!kind.equals("query")) throw error(HttpStatus.BAD_GATEWAY, "La IA devolvió una operación no admitida.");
            ReadOnlyAssistantSql.CompiledQuery plan;
            try { plan = ReadOnlyAssistantSql.compile(answer.path("sql").asText(), allowedTables(currentActor), lookup); }
            catch (IllegalArgumentException ex) {
                return new ChatResponse("La propuesta de la IA no cumple el catálogo y los permisos de lectura vigentes. No se ejecutó ninguna consulta. Puedes reformular la pregunta.", null);
            }
            if (proposals.size() >= 128 || proposals.values().stream().filter(p -> p.owner.equals(actor.getId())).count() >= 8)
                throw error(HttpStatus.TOO_MANY_REQUESTS, "Hay demasiadas propuestas pendientes. Espera a que expiren antes de continuar.");
            String id = UUID.randomUUID().toString();
            Instant expires = Instant.now().plus(PROPOSAL_TTL);
            synchronized (this) {
                if (epoch != connectionEpoch())
                    throw error(HttpStatus.CONFLICT, "La conexión cambió durante la respuesta. Solicita una nueva propuesta.");
                if (request.excel() != null) ensureExcelAccess(authentication, excelOwner, plan.table(), request.excel().attachmentId());
                proposals.put(id, new Proposal(actor.getId(), plan, expires, epoch, excelOwner,
                        request.excel() == null ? null : request.excel().attachmentId(),
                        request.excel() == null ? null : excel.attachmentExpiration(excelOwner, request.excel().attachmentId())));
            }
            if (selected != null) explanation += " Lista: " + selected.values().size() + " criterios distintos; "
                    + selected.emptyRows() + " vacíos y " + selected.duplicateRows() + " duplicados omitidos.";
            return new ChatResponse(explanation, new ProposalView(id, plan.preview(), expires));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "La espera del asistente fue interrumpida. Puedes reintentar tu pregunta.");
        } finally {
            if (acquiredTurn) inferenceTurn.release();
            generationSlots.release();
            generating.remove(actor.getId());
        }
    }

    public synchronized Operation execute(Authentication authentication, String proposalId) {
        User actor = requireCatalog(authentication);
        requireEnabled();
        synchronizeConnection();
        requireBackupPermission(actor);
        cleanup();
        RunningOperation existing = operations.get(proposalId);
        if (existing != null && existing.owner.equals(actor.getId())) {
            requireTable(authentication, existing.table);
            if (existing.proposal.attachmentId != null)
                ensureExcelAccess(authentication, existing.proposal.excelOwner, existing.table, existing.proposal.attachmentId);
            return existing.view();
        }
        Proposal proposal = proposals.get(proposalId);
        if (proposal == null || !proposal.owner.equals(actor.getId()) || !Instant.now().isBefore(proposal.expires)
                || proposal.epoch != connectionEpoch())
            throw error(HttpStatus.NOT_FOUND, "La propuesta no existe o expiró. Solicita una nueva.");
        if (operations.size() >= 128 || operations.values().stream().anyMatch(op -> op.owner.equals(actor.getId()) && op.pending()))
            throw error(HttpStatus.TOO_MANY_REQUESTS, "Ya existe una consulta en curso o se alcanzó el límite temporal de operaciones.");
        requireTable(authentication, proposal.plan.table());
        if (proposal.attachmentId != null) ensureExcelAccess(authentication, proposal.excelOwner, proposal.plan.table(), proposal.attachmentId);
        RunningOperation operation = new RunningOperation(proposalId, actor.getId(), proposal);
        operations.put(proposalId, operation);
        try { workers.execute(() -> run(authentication, proposal, operation)); }
        catch (java.util.concurrent.RejectedExecutionException ex) {
            operations.remove(proposalId, operation);
            throw error(HttpStatus.TOO_MANY_REQUESTS, "El asistente está ocupado. Intenta de nuevo después.");
        }
        proposals.remove(proposalId, proposal);
        return operation.view();
    }

    public Operation operation(Authentication authentication, String operationId) {
        Long owner = requireCatalog(authentication).getId();
        requireEnabled();
        synchronizeConnection();
        cleanup();
        RunningOperation operation = operations.get(operationId);
        if (operation == null || !operation.owner.equals(owner)) throw error(HttpStatus.NOT_FOUND, "No se encontró la operación.");
        requireTable(authentication, operation.table);
        if (operation.proposal.attachmentId != null)
            ensureExcelAccess(authentication, operation.proposal.excelOwner, operation.table, operation.proposal.attachmentId);
        return operation.view();
    }

    private void run(Authentication authentication, Proposal proposal, RunningOperation operation) {
        try (var permit = maintenance.tryEnterWork()) {
            if (permit == null) {
                operation.fail("La base esta en mantenimiento por importacion total. Solicita una nueva consulta cuando finalice.");
                return;
            }
            if (!operation.pending() || proposal.epoch != connectionEpoch()) return;
            User actor = requireTable(authentication, proposal.plan.table());
            requireEnabled();
            requireBackupPermission(actor);
            var backup = backups.createJob(actor);
            operation.setBackup(backup.jobId());
            Instant deadline = Instant.now().plusSeconds(150);
            while (!backup.estado().equals("LISTO")) {
                if (!operation.pending() || Thread.currentThread().isInterrupted()) return;
                if (Set.of("ERROR", "EXPIRADO").contains(backup.estado()) || !Instant.now().isBefore(deadline)) {
                    operation.fail("No se completó el respaldo previo. No se ejecutó la consulta.");
                    return;
                }
                Thread.sleep(500);
                backup = backups.getJob(actor, backup.jobId());
            }
            if (!operation.pending() || proposal.epoch != connectionEpoch()) return;
            // LISTO alone is insufficient if the file disappeared or is empty.
            var payload = backups.getDownloadPayload(actor, backup.jobId());
            try (InputStream file = payload.resource().getInputStream()) {
                if (payload.contentLength() <= 0 || file.read() == -1) {
                    operation.fail("El respaldo no está disponible. No se ejecutó la consulta.");
                    return;
                }
            }
            User current = requireTable(authentication, proposal.plan.table());
            if (proposal.attachmentId != null) ensureExcelAccess(authentication, proposal.excelOwner, proposal.plan.table(), proposal.attachmentId);
            requireBackupPermission(current);
            requireEnabled();
            if (!Instant.now().isBefore(proposal.expires)) {
                operation.fail("La propuesta expiró antes de ejecutar. Solicita una nueva consulta.");
                return;
            }
            if (!operation.pending() || proposal.epoch != connectionEpoch()) return;
            QueryResult result = queries.execute(proposal.plan);
            requireTable(authentication, proposal.plan.table()); // Revoked table access also prevents returning collected rows.
            if (proposal.attachmentId != null) ensureExcelAccess(authentication, proposal.excelOwner, proposal.plan.table(), proposal.attachmentId);
            if (operation.pending() && proposal.epoch == connectionEpoch()) operation.complete(result);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            operation.fail("La operación fue interrumpida. No hay un resultado disponible.");
        } catch (Exception ex) {
            operation.fail("No se pudo completar el respaldo o la consulta de lectura. No se realizó ninguna escritura en la base de datos.");
        }
    }

    private User requireCatalog(Authentication authentication) {
        User user = access.requireRead(authentication);
        if (allowedTables(user).isEmpty()) throw error(HttpStatus.FORBIDDEN,
                "Necesitas un permiso de consulta de Productos, Proveedores, Stock, Producción o reportes de almacén para el catálogo del asistente.");
        return user;
    }

    private User requireTable(Authentication authentication, String table) {
        User user = requireCatalog(authentication);
        if (table == null || !allowedTables(user).contains(table)) throw error(HttpStatus.FORBIDDEN,
                "No tienes permiso vigente para consultar esta información desde el asistente.");
        return user;
    }

    /** An assistant grant never implies access to the business modules it can describe. */
    private Set<String> allowedTables(User user) {
        if (master(user)) return ReadOnlyAssistantSql.tableNames();
        Set<String> tables = new LinkedHashSet<>();
        int products = UserAccessEvaluator.tabNivel(user, ModuloSistema.PRODUCTOS, "CONSULTA_PRODUCTOS")
                .orElseGet(() -> UserAccessEvaluator.tabNivel(user, ModuloSistema.PRODUCTOS, "MAIN").orElse(0));
        if (products >= 1) tables.addAll(Set.of("asistente_productos", "asistente_materiales"));
        // Proveedores uses the maximum module level, including its legacy MAIN grant.
        if (UserAccessEvaluator.maxNivelForModulo(user, ModuloSistema.PROVEEDORES).orElse(0) >= 1)
            tables.add("asistente_proveedores");
        if (canRead(user, ModuloSistema.STOCK, "CONSOLIDADO"))
            tables.addAll(Set.of("asistente_stock", "asistente_stock_lotes"));
        if (canRead(user, ModuloSistema.STOCK, "KARDEX")) tables.add("asistente_movimientos");
        if (canRead(user, ModuloSistema.STOCK, "HISTORIAL_TRANSACCIONES_ALMACEN")) tables.add("asistente_transacciones");
        if (canRead(user, ModuloSistema.PRODUCCION, "HISTORIAL")) tables.add("asistente_ordenes_produccion");
        if (canRead(user, ModuloSistema.PRODUCCION, "CREAR_ORDEN_FABRICACION", "PROGRAMACION_MPS_OF", "APROBACION_MPS_OF"))
            tables.add("asistente_ordenes_fabricacion");
        if (canRead(user, ModuloSistema.TRANSACCIONES_ALMACEN, "INGRESO_PRODUCTO_TERMINADO"))
            tables.add("asistente_reportes_produccion");
        return Set.copyOf(tables);
    }

    private static boolean canRead(User user, ModuloSistema module, String... tabs) {
        for (String tab : tabs) if (UserAccessEvaluator.tabNivel(user, module, tab).orElse(0) >= 1) return true;
        return false;
    }

    /** Excel host bridge: only this layer knows Exotic security, catalog and JDBC. */
    public Capabilities excelCapabilities(Authentication authentication) {
        User actor = requireCatalog(authentication);
        requireEnabled();
        excelOwner(authentication);
        List<Capability> capabilities = allowedTables(actor).stream().sorted().map(table -> new Capability(table,
                table.replace("asistente_", "").replace('_', ' '), ReadOnlyAssistantSql.lookupFields(table)))
                .filter(capability -> !capability.fields().isEmpty()).toList();
        return new Capabilities(capabilities, 2L * 1024 * 1024, 5000, 50_000);
    }

    public AttachmentView uploadExcel(Authentication authentication, String name, long size, InputStream input) {
        Owner owner = excelOwner(authentication);
        AttachmentView attachment = excel.upload(owner, name, size, input);
        try { ensureExcelAccess(authentication, owner, null, attachment.id()); }
        catch (RuntimeException ex) { excel.removeAttachment(owner, attachment.id()); throw ex; }
        return attachment;
    }

    public void removeExcel(Authentication authentication, String id) {
        Owner owner = excelOwner(authentication);
        excel.removeAttachment(owner, id);
        proposals.values().removeIf(p -> owner.equals(p.excelOwner) && id.equals(p.attachmentId));
        operations.values().removeIf(op -> {
            if (!owner.equals(op.proposal.excelOwner) || !id.equals(op.proposal.attachmentId)) return false;
            op.cancel(); return true;
        });
    }

    public ExportView startExcelExport(Authentication authentication, String operationId) {
        Owner owner = excelOwner(authentication);
        cleanup();
        RunningOperation operation = operations.get(operationId);
        if (operation == null || !operation.proposal.excelOwner.equals(owner))
            throw error(HttpStatus.NOT_FOUND, "No se encontró la consulta de esta sesión.");
        if (!"COMPLETE".equals(operation.view().state())) throw error(HttpStatus.CONFLICT, "Completa primero la consulta de lectura.");
        Proposal proposal = operation.proposal;
        ensureExcelAccess(authentication, owner, operation.table, proposal.attachmentId);
        requireBackupPermission(requireTable(authentication, operation.table));
        ReadOnlyAssistantSql.CompiledQuery plan = ReadOnlyAssistantSql.compileExport(proposal.plan.preview(),
                allowedTables(requireCatalog(authentication)), proposal.plan.lookup());
        Map<String, String> metadata = new java.util.LinkedHashMap<>();
        metadata.put("Origen", "Consulta autorizada de " + operation.table.replace("asistente_", "").replace('_', ' '));
        metadata.put("Solicitud de exportación (UTC)", Instant.now().toString());
        metadata.put("Alcance", plan.requestedLimit() == null ? "Búsqueda completa dentro del presupuesto de exportación"
                : "Límite lógico de la consulta: " + plan.requestedLimit());
        metadata.put("Versión del catálogo", context.version());
        metadata.put("Frescura", "Nueva lectura; los datos pueden cambiar respecto de la vista previa.");
        if (plan.lookup() != null) metadata.put("Lista de entrada", plan.lookup().values().size() + " criterios distintos; coincidencia exacta.");
        Runnable authorize = () -> ensureExcelAccess(authentication, owner, operation.table, proposal.attachmentId);
        return excel.startExport(owner, operationId, operation.table, proposal.attachmentId, metadata, sink -> {
            try (var permit = maintenance.tryEnterWork()) {
                if (permit == null) throw error(HttpStatus.CONFLICT, "La base está en mantenimiento.");
                authorize.run();
                User actor = requireTable(authentication, operation.table);
                requireBackupPermission(actor);
                var backup = backups.createJob(actor);
                Instant deadline = Instant.now().plusSeconds(150);
                while (!"LISTO".equals(backup.estado())) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    authorize.run();
                    if (Set.of("ERROR", "EXPIRADO").contains(backup.estado()) || !Instant.now().isBefore(deadline))
                        throw error(HttpStatus.CONFLICT, "No se completó el respaldo previo.");
                    Thread.sleep(500);
                    backup = backups.getJob(requireTable(authentication, operation.table), backup.jobId());
                }
                var payload = backups.getDownloadPayload(requireTable(authentication, operation.table), backup.jobId());
                try (InputStream file = payload.resource().getInputStream()) {
                    if (payload.contentLength() <= 0 || file.read() < 0) throw error(HttpStatus.CONFLICT, "El respaldo previo no está disponible.");
                }
                authorize.run();
                final long[] nextCheck = {0};
                Runnable checkpoint = () -> {
                    if (System.nanoTime() >= nextCheck[0]) { authorize.run(); nextCheck[0] = System.nanoTime() + TimeUnit.SECONDS.toNanos(1); }
                };
                metadata.put("Inicio de lectura de datos (UTC)", Instant.now().toString());
                queries.stream(plan, new AgentAssistantQueryRepository.QuerySink() {
                    @Override public void columns(List<String> columns) throws Exception { sink.columns(columns); }
                    @Override public void row(List<Object> row) throws Exception { sink.row(row); }
                }, checkpoint);
                metadata.put("Fin de lectura de datos (UTC)", Instant.now().toString());
                authorize.run();
            }
        }, () -> {
            authorize.run();
            requireBackupPermission(requireTable(authentication, operation.table));
        });
    }

    public ExportView excelExport(Authentication authentication, String id) {
        Owner owner = excelOwner(authentication);
        String table = excel.exportTable(owner, id);
        ensureExcelAccess(authentication, owner, table, null);
        requireBackupPermission(requireTable(authentication, table));
        return excel.export(owner, id);
    }

    public void cancelExcelExport(Authentication authentication, String id) {
        excel.cancelExport(excelOwner(authentication), id);
    }

    public long excelExportSize(Authentication authentication, String id) throws java.io.IOException {
        excelExport(authentication, id);
        return excel.exportSize(excelOwner(authentication), id);
    }

    public void downloadExcel(Authentication authentication, String id, java.io.OutputStream output) throws java.io.IOException {
        Owner owner = excelOwner(authentication);
        String table = excel.exportTable(owner, id);
        excel.download(owner, id, output, () -> {
            ensureExcelAccess(authentication, owner, table, null);
            requireBackupPermission(requireTable(authentication, table));
        });
    }

    private Owner excelOwner(Authentication authentication) {
        User actor = requireCatalog(authentication);
        requireEnabled();
        try {
            if (!(authentication.getCredentials() instanceof String token)) throw new IllegalArgumentException();
            var claims = tokens.parseClaims(token);
            if (!authentication.getName().equals(claims.getSubject()) || claims.getExpiration() == null
                    || !Instant.now().isBefore(claims.getExpiration().toInstant())) throw new IllegalArgumentException();
        } catch (RuntimeException ex) { throw error(HttpStatus.UNAUTHORIZED, "La sesión caducó. Vuelve a iniciar sesión."); }
        return owner(actor, authentication);
    }

    private Owner owner(User actor, Authentication authentication) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(
                    String.valueOf(authentication.getCredentials()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return new Owner(actor.getId().toString(), java.util.HexFormat.of().formatHex(digest) + ":" + connectionEpoch());
        } catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    private void ensureExcelAccess(Authentication authentication, Owner expected, String table, String attachmentId) {
        Owner current = excelOwner(authentication);
        if (!current.equals(expected)) throw error(HttpStatus.CONFLICT, "La sesión o conexión cambió. Solicita una nueva operación.");
        if (table != null) requireTable(authentication, table);
        if (attachmentId != null) excel.requireAttachment(current, attachmentId);
    }

    private void requireBackupPermission(User user) {
        if (!master(user) && UserAccessEvaluator.tabNivel(user, ModuloSistema.OPERACIONES_CRITICAS_BD, "EXPORTACION_DATOS").orElse(0) < 1)
            throw new BackupPermissionRequired();
    }

    private static boolean master(User user) {
        return "master".equalsIgnoreCase(user.getUsername()) || "super_master".equalsIgnoreCase(user.getUsername());
    }

    private void requireEnabled() {
        if (!gateway.map(AssistantAiGateway::enabled).orElse(false))
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "El asistente no tiene un proveedor de IA habilitado.");
    }

    private String generate(List<AssistantAiGateway.Turn> turns, Set<String> tables, String extraContext) {
        try {
            return gateway.orElseThrow(() -> error(HttpStatus.SERVICE_UNAVAILABLE,
                    "El asistente no tiene un proveedor de IA habilitado.")).generate(context.instructions(tables) + extraContext, turns);
        } catch (ResponseStatusException ex) {
            // Provider diagnostics remain outside the public API.
            if (ex.getStatusCode().value() == 429)
                throw error(HttpStatus.TOO_MANY_REQUESTS, "El servicio del asistente está ocupado o alcanzó un límite temporal. Intenta más tarde.");
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "El servicio de IA no está disponible. Intenta más tarde.");
        }
    }

    private List<AssistantAiGateway.Turn> validateHistory(List<AssistantAiGateway.Turn> history) {
        if (history == null) return new ArrayList<>();
        if (history.size() > 10) throw error(HttpStatus.BAD_REQUEST, "El historial enviado es demasiado largo.");
        int length = 0;
        for (var turn : history) {
            if (turn == null || turn.role() == null || !Set.of("user", "assistant").contains(turn.role()) || turn.content() == null || turn.content().length() > 4000)
                throw error(HttpStatus.BAD_REQUEST, "El historial contiene mensajes no admitidos.");
            length += turn.content().length();
        }
        if (length > 14000) throw error(HttpStatus.BAD_REQUEST, "El historial enviado es demasiado largo.");
        return new ArrayList<>(history);
    }

    private void cleanup() {
        Instant now = Instant.now();
        proposals.values().removeIf(p -> !now.isBefore(p.expires)
                || p.attachmentExpires != null && !now.isBefore(p.attachmentExpires));
        operations.values().removeIf(op -> {
            if (op.proposal.attachmentExpires != null && !now.isBefore(op.proposal.attachmentExpires)) {
                op.cancel(); return true;
            }
            return !op.pending() && !now.isBefore(op.created.plus(OPERATION_TTL));
        });
    }

    private static ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }

    @PreDestroy
    void shutdown() {
        operations.values().forEach(RunningOperation::cancel);
        workers.shutdownNow();
        expiration.shutdownNow();
        proposals.clear();
        operations.clear();
    }

    public record ChatRequest(String message, List<AssistantAiGateway.Turn> history, LookupRequest excel) {
        public ChatRequest(String message, List<AssistantAiGateway.Turn> history) { this(message, history, null); }
    }
    public record ChatResponse(String message, ProposalView proposal) { }
    public record ProposalView(String id, String sql, Instant expiresAt) { }
    public record AssistantStatus(boolean enabled, boolean available, String message, boolean readOnly, String connectionId,
                                  AssistantAiGateway.Usage usage) { }
    public record Operation(String id, String state, String message, String sql, QueryResult result, String backupId) { }
    public static final class BackupPermissionRequired extends ResponseStatusException {
        public BackupPermissionRequired() {
            super(HttpStatus.FORBIDDEN, "La ejecución requiere el permiso independiente de respaldo y exportación de datos. El permiso del asistente no lo concede.");
        }
    }
    private record Proposal(Long owner, ReadOnlyAssistantSql.CompiledQuery plan, Instant expires, long epoch,
                            Owner excelOwner, String attachmentId, Instant attachmentExpires) { }

    private static final class RunningOperation {
        private final String id;
        private final Long owner;
        private final String sql;
        private final String table;
        private final Proposal proposal;
        private final Instant created = Instant.now();
        private String state = "BACKING_UP";
        private String message = "Generando respaldo previo; la consulta todavía no se ejecutó.";
        private String backupId;
        private QueryResult result;
        private RunningOperation(String id, Long owner, Proposal proposal) {
            this.id = id; this.owner = owner; this.sql = proposal.plan.preview(); this.table = proposal.plan.table();
            this.proposal = proposal;
        }
        private synchronized boolean pending() { return state.equals("BACKING_UP"); }
        private synchronized void setBackup(String id) { backupId = id; }
        private synchronized void complete(QueryResult value) {
            if (!pending()) return;
            result = value;
            message = value.truncated() ? "Consulta completada. El resultado está limitado o truncado. El respaldo previo es temporal (15 minutos)."
                    : "Consulta de lectura completada. El respaldo previo es temporal (15 minutos).";
            state = "COMPLETE";
        }
        private synchronized void fail(String reason) { result = null; message = reason; state = "FAILED"; }
        private synchronized void cancel() { fail("La operación fue cancelada y su resultado se descartó."); }
        private synchronized Operation view() { return new Operation(id, state, message, sql, result, backupId); }
    }
}
