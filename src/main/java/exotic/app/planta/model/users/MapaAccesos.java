package exotic.app.planta.model.users;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * Catalogo estatico de tabs validos por modulo.
 */
public final class MapaAccesos {

    private static final Map<ModuloSistema, Set<String>> TABS_POR_MODULO = new EnumMap<>(ModuloSistema.class);

    static {
        for (ModuloSistema modulo : ModuloSistema.values()) {
            TABS_POR_MODULO.put(modulo, Set.of("MAIN"));
        }

        TABS_POR_MODULO.put(ModuloSistema.USUARIOS, Set.of("GESTION_USUARIOS", "INFO_NIVELES", "NOTIFICACIONES"));
        TABS_POR_MODULO.put(ModuloSistema.PRODUCTOS, Set.of(
                "MAIN", // Compatibilidad con asignaciones anteriores a los tabs de Productos.
                "CODIFICAR_MATERIAL", "CONSULTA_PRODUCTOS",
                "CODIFICAR_TERMINADO_SEMITERMINADO", "CATEGORIAS",
                "MODIFICACIONES_PRODUCTOS", "DEFINIR_PROCESO", "CONSULTAR_PROCESOS",
                "CREAR_RECURSO_PRODUCCION", "CONSULTAR_RECURSOS_PRODUCCION", "PROCESS_DESIGNER"
        ));
        TABS_POR_MODULO.put(ModuloSistema.ACTIVOS, Set.of("INCORPORACION", "CREAR_OC_AF", "REPORTES_OC_AF", "REPORTES_ACTIVOS_FIJOS"));
        TABS_POR_MODULO.put(
                ModuloSistema.BINTELLIGENCE,
                Set.of("INFORMES_DIARIOS", "INFORMES_GLOBALES", "TRAZABILIDAD", "PERSONAL")
        );
        TABS_POR_MODULO.put(ModuloSistema.CLIENTES, Set.of("REGISTRAR_CLIENTE", "CONSULTAR_CLIENTES"));
        TABS_POR_MODULO.put(ModuloSistema.COMPRAS, Set.of("CREAR_OCM", "REPORTES_ORDENES_COMPRA", "PUNTOS_REORDEN"));
        TABS_POR_MODULO.put(ModuloSistema.SEGUIMIENTO_PRODUCCION, Set.of("CREAR_AREA_PRODUCCION", "CONSULTA_AREAS_OPERATIVAS"));
        TABS_POR_MODULO.put(ModuloSistema.MASTER_DIRECTIVES, Set.of("MAIN"));
        TABS_POR_MODULO.put(ModuloSistema.OPERACIONES_CRITICAS_BD, Set.of("CARGAS_MASIVAS", "ELIMINACIONES_FORZADAS", "EXPORTACION_DATOS"));
        TABS_POR_MODULO.put(ModuloSistema.ADMINISTRACION_GLOBAL, Set.of("IDENTIDAD_LEGAL", "JORNADA_LABORAL", "REGISTRO_VISITANTES"));
        TABS_POR_MODULO.put(ModuloSistema.ORGANIGRAMA, Set.of("ORGANIGRAMA", "MISION_VISION"));
        TABS_POR_MODULO.put(
                ModuloSistema.CALIDAD,
                Set.of(
                        "VERSIONADO_CONTROL_PROCESO",
                        "DILIGENCIAR_CONTROL_PROCESO",
                        "HISTORIAL_CONTROL_PROCESO",
                        "PLANES_CONTROL_CALIDAD",
                        "REGISTRAR_CONTROL_CALIDAD",
                        "DESVIACIONES_CONTROL_CALIDAD",
                        "HISTORIAL_CONTROL_CALIDAD",
                        "REVISION_LIBERACION_LOTES",
                        "CATALOGO_FORMULACION"
                )
        );
        TABS_POR_MODULO.put(ModuloSistema.PAGOS_PROVEEDORES, Set.of("ASENTAR_TRANSACCIONES_ALMACEN", "FACTURAS_VENCIDAS"));
        TABS_POR_MODULO.put(ModuloSistema.PERSONAL_PLANTA, Set.of("INCORPORACION", "CONSULTA", "ASIGNACION_CARGOS", "PERMISOS", "APROBACIONES", "CONTROL_VISITANTES"));
        TABS_POR_MODULO.put(
                ModuloSistema.PRODUCCION,
                Set.of(
                        "CREAR_ODP_MANUALMENTE",
                        "HISTORIAL",
                        "PARAMETROS_POR_CATEGORIA",
                        "PLANEACION_PRODUCCION",
                        "PROGRAMACION_PRODUCCION",
                        "MONITOREAR_AREAS_OPERATIVAS",
                        "APROBACION_MPS_WEEK",
                        "PROGRAMACION_MPS_OF",
                        "APROBACION_MPS_OF",
                        "CONSULTAR_BATCH_RECORD",
                        "PLANES_CONTROL_PROCESO",
                        "REGISTRAR_CONTROL_PROCESO",
                        "DESVIACIONES_CONTROL_PROCESO",
                        "HISTORIAL_CONTROL_PROCESO",
                        "CREAR_ORDEN_FABRICACION"
                )
        );
        TABS_POR_MODULO.put(ModuloSistema.PROVEEDORES, Set.of("CODIFICAR_PROVEEDOR", "CONSULTAR_PROVEEDORES"));
        TABS_POR_MODULO.put(ModuloSistema.STOCK, Set.of("CONSOLIDADO", "KARDEX", "HISTORIAL_TRANSACCIONES_ALMACEN"));
        TABS_POR_MODULO.put(ModuloSistema.TRANSACCIONES_ALMACEN, Set.of("INGRESO_OCM", "DISPENSACION_V2", "HISTORIAL_DISPENSACIONES", "INGRESO_PRODUCTO_TERMINADO", "GESTION_AVERIAS", "AJUSTES_INVENTARIO"));
        TABS_POR_MODULO.put(ModuloSistema.VENTAS, Set.of("CREAR_VENTA", "HISTORIAL_VENTAS", "REPORTES", "CREAR_VENDEDOR_NUEVO"));
    }

    private MapaAccesos() {
    }

    public static Set<String> allowedTabIds(ModuloSistema modulo) {
        return TABS_POR_MODULO.getOrDefault(modulo, Set.of());
    }

    public static boolean containsTab(ModuloSistema modulo, String tabId) {
        return allowedTabIds(modulo).contains(tabId);
    }

    public static void validateAssignments(ModuloSistema modulo, Set<String> tabIds) {
        for (String tabId : tabIds) {
            if (!containsTab(modulo, tabId)) {
                throw new IllegalArgumentException("Tab no permitido para el modulo " + modulo + ": " + tabId);
            }
        }
    }

    /** El asistente distingue únicamente consulta y consulta con escritura. */
    public static void validateNivel(ModuloSistema modulo, String tabId, int nivel) {
        if (modulo == ModuloSistema.AGENT_ASSISTANT && (nivel < 1 || nivel > 2)) {
            throw new IllegalArgumentException("El asistente admite nivel 1 (consulta) o 2 (consulta y escritura): " + tabId);
        }
    }
}
