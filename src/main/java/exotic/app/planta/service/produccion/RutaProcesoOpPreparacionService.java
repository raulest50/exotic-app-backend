package exotic.app.planta.service.produccion;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import exotic.app.planta.model.producto.Producto;
import exotic.app.planta.model.producto.SemiTerminado;
import exotic.app.planta.model.producto.manufacturing.snapshots.ManufacturingVersions;
import exotic.app.planta.model.produccion.OrdenProduccion;
import exotic.app.planta.model.produccion.ruprocatdesigner.RutaProcesoCatVersion;
import exotic.app.planta.model.produccion.ruprocatdesigner.RutaProcesoNode;
import exotic.app.planta.repo.producto.ProductoRepo;
import exotic.app.planta.repo.producto.manufacturing.snapshots.ManufacturingVersionRepo;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/** Resuelve una vez los roles de una OP; los consumidores operativos leen su snapshot. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RutaProcesoOpPreparacionService {
    public static final int SCHEMA_VERSION = 1;

    private final ProductoRepo productoRepo;
    private final ManufacturingVersionRepo manufacturingVersionRepo;
    private final ObjectMapper objectMapper;

    public boolean usaRolesPorEtapa(OrdenProduccion orden) {
        return orden != null && (orden.getConfiguracionRutaOpJson() != null
                || orden.getRutaProcesoCatVersion() != null
                && orden.getRutaProcesoCatVersion().getRolesSchemaVersion() != null);
    }

    public void congelar(OrdenProduccion orden, RutaProcesoCatVersion ruta,
                         List<MaterialRequirementSnapshotService.RequirementView> requerimientos) {
        congelar(orden, ruta, requerimientos, new HashMap<>());
    }

    public void congelar(OrdenProduccion orden, RutaProcesoCatVersion ruta,
                         List<MaterialRequirementSnapshotService.RequirementView> requerimientos,
                         Map<String, ManufacturingVersions> versionesIntegradas) {
        if (ruta == null || ruta.getRolesSchemaVersion() == null) return;
        if (!Objects.equals(ruta.getRolesSchemaVersion(), SCHEMA_VERSION))
            throw new IllegalStateException("La version de roles de la ruta no es compatible.");
        if (orden.getOrdenId() != 0 || orden.getConfiguracionRutaOpJson() != null)
            throw new IllegalStateException("La aplicabilidad de la ruta solo se congela al crear la OP.");

        Producto principal = (Producto) Hibernate.unproxy(orden.getProducto());
        List<TrabajoOp> trabajos = new ArrayList<>();
        recorrer(principal, orden.getManufacturingVersion(), principal.getProductoId(),
                new LinkedHashSet<>(), versionesIntegradas, trabajos);
        Set<String> fisicos = requerimientos.stream()
                .filter(MaterialRequirementSnapshotService.RequirementView::esSemiterminadoFisico)
                .filter(r -> r.cantidad() != null && r.cantidad().signum() > 0)
                .map(MaterialRequirementSnapshotService.RequirementView::productoId).collect(Collectors.toSet());
        Set<String> requeridos = requerimientos.stream()
                .filter(r -> r.cantidad() != null && r.cantidad().signum() > 0)
                .map(MaterialRequirementSnapshotService.RequirementView::productoId).collect(Collectors.toSet());
        Map<Integer, RutaProcesoNode> porArea = new HashMap<>();
        List<DecisionNodo> decisiones = new ArrayList<>();
        for (RutaProcesoNode nodo : ruta.getNodes()) {
            if (nodo.getId() == null || nodo.getAreaOperativa() == null
                    || porArea.put(nodo.getAreaOperativa().getAreaId(), nodo) != null)
                throw new IllegalStateException("La ruta no permite identificar inequívocamente sus etapas.");
            Set<String> producidos = nodo.getSemiterminadosProducidos().stream()
                    .map(SemiTerminado::getProductoId).collect(Collectors.toSet());
            List<String> consumos = nodo.getSemiterminadosConsumidos().stream()
                    .map(SemiTerminado::getProductoId).sorted().toList();
            if (consumos.stream().anyMatch(producidos::contains))
                throw new IllegalStateException("Una etapa no puede producir y consumir el mismo semiterminado.");
            List<String> producidosRequeridos = producidos.stream().filter(fisicos::contains).sorted().toList();
            List<String> consumosRequeridos = consumos.stream().filter(requeridos::contains).toList();
            int areaId = nodo.getAreaOperativa().getAreaId();
            List<TrabajoOp> propios = trabajos.stream().filter(t -> t.areaOperativaId() == areaId).toList();
            if (propios.stream().anyMatch(t -> nodo.getProcesoProduccion() == null
                    || !Objects.equals(nodo.getProcesoProduccion().getProcesoId(), t.procesoId())))
                throw new IllegalStateException("El trabajo OP del area " + areaId
                        + " no coincide con el proceso de su etapa. Revise la ruta y los grafos antes de emitir.");
            String motivo = areaId == -1 ? "ALMACEN_GENERAL"
                    : !consumosRequeridos.isEmpty() ? "CONSUMO_REQUERIDO"
                    : !propios.isEmpty() ? "TRABAJO_OP_INTEGRADO"
                    : !producidosRequeridos.isEmpty() ? "PRODUCCION_FISICA_EXTERNA"
                    : "SIN_COINCIDENCIA_EXTERNA";
            decisiones.add(new DecisionNodo(nodo.getId(), nodo.getFrontendId(), areaId,
                    !"PRODUCCION_FISICA_EXTERNA".equals(motivo), motivo,
                    producidosRequeridos, consumosRequeridos, propios));
        }
        for (TrabajoOp trabajo : trabajos) {
            if (!porArea.containsKey(trabajo.areaOperativaId()))
                throw new IllegalStateException("El trabajo integrado del producto " + trabajo.productoId()
                        + " no tiene etapa en la ruta de la OP (area " + trabajo.areaOperativaId() + ").");
        }
        Set<Long> conSucesores = ruta.getEdges().stream().map(e -> {
            if (e.getSourceNode() == null || e.getTargetNode() == null)
                throw new IllegalStateException("La ruta contiene una conexion sin origen o destino.");
            return e.getSourceNode().getId();
        }).collect(Collectors.toSet());
        List<DecisionNodo> terminales = decisiones.stream()
                .filter(d -> !conSucesores.contains(d.rutaProcesoNodeId())).toList();
        if (terminales.size() != 1 || terminales.get(0).areaOperativaId() == -1
                || !terminales.get(0).aplicaEjecucionOp())
            throw new IllegalStateException("La OP necesita una unica etapa final aplicable; revise los roles antes de emitir.");
        for (var req : requerimientos) {
            if (req.rutaProcesoNodeId() != null && decisiones.stream().noneMatch(d ->
                    d.rutaProcesoNodeId().equals(req.rutaProcesoNodeId()) && d.aplicaEjecucionOp()))
                throw new IllegalStateException("El consumo de " + req.productoId()
                        + " no corresponde a una etapa aplicable de la OP.");
        }
        try {
            orden.setConfiguracionRutaOpJson(objectMapper.writeValueAsString(new Preparacion(
                    SCHEMA_VERSION, ruta.getId(), orden.getManufacturingVersion().getId(), decisiones)));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("No se pudo congelar la aplicabilidad de la ruta de la OP.", exception);
        }
    }

    public Preparacion leer(OrdenProduccion orden) {
        if (!usaRolesPorEtapa(orden)) return null;
        if (orden.getConfiguracionRutaOpJson() == null || orden.getConfiguracionRutaOpJson().isBlank())
            throw new IllegalStateException("La OP no tiene la decision operativa congelada de su ruta.");
        try {
            Preparacion preparacion = objectMapper.readValue(orden.getConfiguracionRutaOpJson(), Preparacion.class);
            if (preparacion.schemaVersion() != SCHEMA_VERSION || orden.getRequerimientosMaterialesJson() == null
                    || orden.getRutaProcesoCatVersion() == null
                    || !Objects.equals(orden.getRutaProcesoCatVersion().getRolesSchemaVersion(), SCHEMA_VERSION)
                    || !Objects.equals(preparacion.rutaProcesoVersionId(), orden.getRutaProcesoCatVersion().getId())
                    || orden.getManufacturingVersion() == null
                    || !Objects.equals(preparacion.manufacturingVersionId(), orden.getManufacturingVersion().getId())
                    || preparacion.nodos() == null || preparacion.nodos().isEmpty())
                throw new IllegalStateException("La decision operativa congelada no corresponde a la OP.");
            Set<Long> ids = new HashSet<>();
            for (DecisionNodo decision : preparacion.nodos()) {
                if (decision == null || decision.rutaProcesoNodeId() == null
                        || !ids.add(decision.rutaProcesoNodeId()) || decision.motivo() == null
                        || decision.trabajosOp() == null || decision.consumosRequeridos() == null
                        || decision.producidosRequeridos() == null)
                    throw new IllegalStateException("La decision operativa contiene etapas invalidas.");
            }
            return preparacion;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("No se pudo leer la decision operativa congelada de la OP.", exception);
        }
    }

    public DecisionNodo decision(OrdenProduccion orden, RutaProcesoNode nodo) {
        Preparacion preparacion = leer(orden);
        if (preparacion == null) return null;
        return preparacion.nodos().stream().filter(d -> Objects.equals(d.rutaProcesoNodeId(), nodo.getId())
                        && nodo.getAreaOperativa() != null
                        && d.areaOperativaId() == nodo.getAreaOperativa().getAreaId()).findFirst()
                .orElseThrow(() -> new IllegalStateException("La etapa no tiene decision operativa congelada."));
    }

    private void recorrer(Producto producto, ManufacturingVersions version, String principalId,
                          Set<String> ruta, Map<String, ManufacturingVersions> versiones,
                          List<TrabajoOp> trabajos) {
        if (ruta.size() >= 50 || !ruta.add(producto.getProductoId()))
            throw new IllegalStateException("La receta contiene un ciclo o supera 50 niveles al preparar la OP.");
        if (version == null || version.getProducto() == null
                || !producto.getProductoId().equals(version.getProducto().getProductoId())
                || version.getId() == null || producto.getTipoUnidades() == null || producto.getTipoUnidades().isBlank())
            throw new IllegalStateException("No se puede identificar la version y unidad del trabajo OP de " + producto.getProductoId());
        trabajos.addAll(trabajosGrafo(producto, version, principalId));
        JsonNode insumos = json(version.getInsumosJson(), "receta de " + producto.getProductoId());
        if (!insumos.isArray()) throw new IllegalStateException("La receta no tiene formato de lista al preparar la OP.");
        for (JsonNode item : insumos) {
            String id = text(item, "productoId");
            if (!item.path("cantidadRequerida").isNumber() || item.path("cantidadRequerida").decimalValue().signum() <= 0)
                throw new IllegalStateException("La receta contiene una cantidad invalida al preparar la OP.");
            Producto input = (Producto) Hibernate.unproxy(productoRepo.findById(id)
                    .orElseThrow(() -> new IllegalStateException("Insumo inexistente al preparar la OP: " + id)));
            if (input instanceof SemiTerminado semi && !semi.isRequiereOrdenFabricacion()) {
                ManufacturingVersions hijo = versiones.computeIfAbsent(id, ignored -> manufacturingVersionRepo
                        .findTopByProductoOrderByVersionNumberDesc(semi).orElseThrow(() -> new IllegalStateException(
                                "El semiterminado integrado " + id + " no tiene version de manufactura.")));
                recorrer(semi, hijo, principalId, ruta, versiones, trabajos);
            }
        }
        ruta.remove(producto.getProductoId());
    }

    private List<TrabajoOp> trabajosGrafo(Producto producto, ManufacturingVersions version, String principalId) {
        JsonNode graph = json(version.getProcesoProduccionJson(), "grafo de " + producto.getProductoId());
        if (!graph.path("nodes").isArray() || !graph.path("edges").isArray())
            throw new IllegalStateException("El grafo no permite identificar el trabajo integrado de " + producto.getProductoId());
        Map<String, JsonNode> nodos = new LinkedHashMap<>();
        Map<String, Set<String>> anteriores = new HashMap<>();
        Map<String, Set<String>> siguientes = new HashMap<>();
        for (JsonNode node : graph.path("nodes")) {
            if (nodos.putIfAbsent(text(node, "frontendId"), node) != null)
                throw new IllegalStateException("El grafo contiene identificadores duplicados.");
        }
        for (JsonNode edge : graph.path("edges")) {
            String source = text(edge, "sourceFrontendId"), target = text(edge, "targetFrontendId");
            if (!nodos.containsKey(source) || !nodos.containsKey(target))
                throw new IllegalStateException("El grafo contiene una conexion hacia un nodo inexistente.");
            anteriores.computeIfAbsent(target, ignored -> new LinkedHashSet<>()).add(source);
            siguientes.computeIfAbsent(source, ignored -> new LinkedHashSet<>()).add(target);
        }
        Map<String, Integer> grados = new HashMap<>();
        nodos.keySet().forEach(id -> grados.put(id, anteriores.getOrDefault(id, Set.of()).size()));
        Deque<String> cola = new ArrayDeque<>();
        grados.forEach((id, grado) -> { if (grado == 0) cola.add(id); });
        int visitados = 0;
        while (!cola.isEmpty()) {
            String id = cola.removeFirst(); visitados++;
            for (String siguiente : siguientes.getOrDefault(id, Set.of()))
                if (grados.merge(siguiente, -1, Integer::sum) == 0) cola.addLast(siguiente);
        }
        if (visitados != nodos.size()) throw new IllegalStateException("El grafo contiene ciclos; no se puede determinar el trabajo OP.");
        List<String> targets = nodos.entrySet().stream().filter(e -> "TARGET".equals(e.getValue().path("nodeType").asText()))
                .map(Map.Entry::getKey).toList();
        if (targets.size() != 1) throw new IllegalStateException("El grafo debe identificar un unico producto destino.");
        Set<String> haciaProducto = new HashSet<>(); cola.add(targets.get(0));
        while (!cola.isEmpty()) {
            String id = cola.removeFirst();
            if (haciaProducto.add(id)) cola.addAll(anteriores.getOrDefault(id, Set.of()));
        }
        List<TrabajoOp> result = new ArrayList<>();
        for (var entry : nodos.entrySet()) {
            JsonNode node = entry.getValue();
            if (!"PROCESO".equals(node.path("nodeType").asText()) || !haciaProducto.contains(entry.getKey())) continue;
            if (!node.path("areaOperativaId").canConvertToInt() || node.path("areaOperativaId").intValue() <= 0
                    || !node.path("procesoId").canConvertToInt() || node.path("procesoId").intValue() <= 0)
                throw new IllegalStateException("El trabajo OP no identifica area y proceso de " + producto.getProductoId());
            result.add(new TrabajoOp(producto.getProductoId(), producto.getNombre(), producto.getTipoUnidades().trim(),
                    version.getId(), entry.getKey(), node.path("procesoId").intValue(), node.path("areaOperativaId").intValue(),
                    producto.getProductoId().equals(principalId)));
        }
        return result;
    }

    private JsonNode json(String value, String contexto) {
        try {
            if (value == null || value.isBlank()) throw new IllegalArgumentException("JSON ausente");
            return objectMapper.readTree(value);
        } catch (Exception exception) {
            throw new IllegalStateException("No se pudo interpretar " + contexto + " para preparar la OP.", exception);
        }
    }

    private String text(JsonNode node, String field) {
        String value = node.path(field).asText(null);
        if (value == null || value.isBlank()) throw new IllegalStateException("El grafo o receta no contiene " + field + ".");
        return value.trim();
    }

    public record Preparacion(int schemaVersion, Long rutaProcesoVersionId, Long manufacturingVersionId,
                              List<DecisionNodo> nodos) {}
    public record DecisionNodo(Long rutaProcesoNodeId, String frontendNodeId, int areaOperativaId,
                               boolean aplicaEjecucionOp, String motivo, List<String> producidosRequeridos,
                               List<String> consumosRequeridos, List<TrabajoOp> trabajosOp) {}
    public record TrabajoOp(String productoId, String productoNombre, String unidadMedida,
                            Long manufacturingVersionId, String frontendNodeId, Integer procesoId,
                            int areaOperativaId, boolean productoFinalOrden) {}
}
