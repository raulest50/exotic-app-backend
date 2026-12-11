package exotic.app.planta.service.agentassistant;

import exotic.app.planta.model.inventarios.Movimiento;
import exotic.app.planta.model.inventarios.TransaccionAlmacen;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** A complete, deliberately small SELECT grammar. Model text is never executed. */
public final class ReadOnlyAssistantSql {
    public static final int MAX_ROWS = 200;
    private static final Set<String> FUNCTIONS = Set.of("count", "sum", "avg", "min", "max", "lower", "upper");
    private static final Map<String, TableDefinition> TABLES = definitions();

    private ReadOnlyAssistantSql() { }

    public static CompiledQuery compile(String proposal) {
        return compile(proposal, tableNames());
    }

    public static CompiledQuery compile(String proposal, Set<String> allowedTables) {
        return compile(proposal, allowedTables, null);
    }

    public static CompiledQuery compile(String proposal, Set<String> allowedTables, LookupFilter lookup) {
        return new Parser(proposal, allowedTables, lookup, MAX_ROWS).parse();
    }

    public static CompiledQuery compileExport(String proposal, Set<String> allowedTables, LookupFilter lookup) {
        return new Parser(proposal, allowedTables, lookup, 50_000).parse();
    }

    public static List<String> lookupFields(String table) {
        TableDefinition definition = TABLES.get(table);
        if (definition == null) return List.of();
        Set<String> identifiers = Set.of("producto_id", "proveedor_id", "nombre", "lote_numero", "orden_id",
                "of_id", "transaccion_id", "movimiento_id", "reporte_id");
        return definition.columns.keySet().stream().filter(identifiers::contains).toList();
    }

    /** Server-selected scope; spreadsheet cells are bound data, never SQL syntax. */
    public record LookupFilter(String table, String field, List<String> values) {
        public LookupFilter {
            if (table == null || field == null || !lookupFields(table).contains(field) || values == null || values.isEmpty() || values.size() > 5000
                    || values.stream().anyMatch(v -> v == null || v.isBlank() || v.length() > 512)) throw rejected();
            values = List.copyOf(values);
        }
    }

    public static Set<String> tableNames() { return TABLES.keySet(); }

    public static String catalog() {
        return catalog(tableNames());
    }

    /** The same registry supplies both the prompt and the compiler's allowed projection. */
    public static String catalog(Set<String> allowedTables) {
        StringBuilder result = new StringBuilder("Tablas virtuales autorizadas para este usuario:\n");
        TABLES.forEach((name, definition) -> {
            if (!allowedTables.contains(name)) return;
            result.append(name).append(": ")
                    .append(definition.columns.entrySet().stream()
                            .map(column -> column.getKey() + "(" + column.getValue() + ")")
                            .collect(Collectors.joining(", ")))
                    .append(".\n").append(definition.notes).append('\n');
        });
        return result.append("""
                Ninguna otra tabla o columna está autorizada. No inferir permisos por el historial.
                No sumar cantidades de unidades distintas; agrupar por producto y tipo_unidades.
                Fechas: literales ISO 'YYYY-MM-DD'; para un día en una columna con hora usar
                >= 'YYYY-MM-DD' AND < 'día siguiente'. No usar funciones de fecha ni CURRENT_DATE.
                SQL admitido: un SELECT sobre UNA tabla virtual, columnas explícitas, AS alias,
                WHERE con comparaciones, AND/OR/NOT, paréntesis, LIKE/ILIKE, IN y IS NULL;
                GROUP BY, ORDER BY y LIMIT. COUNT(*), COUNT(DISTINCT columna), SUM/AVG/MIN/MAX/LOWER/UPPER.
                Identificadores sin comillas, literales de texto con comillas simples.
                El servidor limita la vista previa a 200 filas; la descarga completa tiene límites propios.
                No añadas LIMIT por ese límite técnico: úsalo solo si el usuario pide explícitamente un top o cantidad máxima.
                No usar SELECT *, WITH, JOIN, subconsultas, UNION, casts, esquemas, comentarios ni otras funciones.
                """).toString();
    }

    public record CompiledQuery(String sql, List<Object> parameters, int rowLimit, String preview, String table,
                                LookupFilter lookup, Integer requestedLimit) {
        public CompiledQuery { parameters = List.copyOf(parameters); }
        public CompiledQuery(String sql, List<Object> parameters, int rowLimit, String preview, String table) {
            this(sql, parameters, rowLimit, preview, table, null, null);
        }
    }

    private record TableDefinition(Map<String, String> columns, String sql, String notes) { }

    private static TableDefinition table(String sql, String notes, String... fields) {
        Map<String, String> columns = new LinkedHashMap<>();
        for (String field : fields) {
            int separator = field.indexOf(':');
            columns.put(field.substring(0, separator), field.substring(separator + 1));
        }
        return new TableDefinition(Collections.unmodifiableMap(columns), sql, notes);
    }

    /** All joins and inventory calculations are server-owned, never generated by the model. */
    private static Map<String, TableDefinition> definitions() {
        Map<String, TableDefinition> tables = new LinkedHashMap<>();
        String productColumns = "producto_id, nombre, tipo_producto, tipo_unidades, inventareable, stock_minimo, fecha_creacion";
        String[] productFields = {"producto_id:texto", "nombre:texto", "tipo_producto:M/S/T", "tipo_unidades:texto",
                "inventareable:booleano", "stock_minimo:número", "fecha_creacion:fecha y hora"};
        tables.put("asistente_productos", table("SELECT " + productColumns
                + " FROM public.productos WHERE tipo_producto IN ('M','S','T')",
                "Catálogo de materiales, semiterminados y terminados. stock_minimo es un umbral, no existencia.", productFields));
        List<String> materialFields = new ArrayList<>(List.of(productFields));
        materialFields.addAll(List.of("tipo_material:1 materia prima / 2 empaque", "punto_reorden:número", "consumo_directo:booleano"));
        tables.put("asistente_materiales", table("SELECT " + productColumns
                + ", tipo_material, punto_reorden, consumo_directo FROM public.productos WHERE tipo_producto = 'M'",
                "Solo materiales. punto_reorden=-1 desactiva su alerta; no es el saldo actual.", materialFields.toArray(String[]::new)));
        tables.put("asistente_proveedores", table("""
                SELECT p.id AS proveedor_id, p.nombre, p.tipo_identificacion, p.ciudad, p.departamento,
                       p.fecha_registro, p.condicion_pago, p.lead_time_negociado,
                       p.limite_recepciones_parciales_ocm,
                       (0 = ANY(p.categorias)) AS categoria_servicios_operativos,
                       (1 = ANY(p.categorias)) AS categoria_materias_primas,
                       (2 = ANY(p.categorias)) AS categoria_materiales_empaque,
                       (3 = ANY(p.categorias)) AS categoria_servicios_administrativos,
                       (4 = ANY(p.categorias)) AS categoria_equipos_otros_servicios
                FROM public.proveedores p
                """,
                "Una fila por proveedor, aunque tenga varias categorías. proveedor_id es la identificación comercial (CC/NIT), no la clave interna. "
                        + "Las categorías son clasificaciones del maestro, no vínculos con materiales concretos; NULL indica clasificación desconocida. "
                        + "lead_time_negociado son días calendario de referencia; NULL indica sin configurar, no mide desempeño real. "
                        + "limite_recepciones_parciales_ocm es un límite configurado, no las recepciones restantes de una compra. "
                        + "condicion_pago conserva el texto almacenado sin normalizar códigos. No hay campo activo/inactivo. "
                        + "No incluye contactos, documentos, régimen tributario, órdenes, pagos ni precios.",
                "proveedor_id:texto", "nombre:texto", "tipo_identificacion:0 CC / 1 NIT",
                "ciudad:texto o nulo", "departamento:texto o nulo", "fecha_registro:fecha y hora",
                "condicion_pago:texto literal", "lead_time_negociado:número o nulo",
                "limite_recepciones_parciales_ocm:número",
                "categoria_servicios_operativos:booleano o nulo", "categoria_materias_primas:booleano o nulo",
                "categoria_materiales_empaque:booleano o nulo", "categoria_servicios_administrativos:booleano o nulo",
                "categoria_equipos_otros_servicios:booleano o nulo"));
        tables.put("asistente_stock", table("""
                SELECT p.producto_id, p.nombre, p.tipo_producto, p.tipo_unidades, p.stock_minimo,
                       p.tipo_material, p.punto_reorden,
                       COALESCE(s.saldo_fisico, 0) AS saldo_fisico,
                       COALESCE(s.saldo_general, 0) AS saldo_general,
                       COALESCE(s.saldo_averias, 0) AS saldo_averias,
                       COALESCE(s.saldo_calidad, 0) AS saldo_calidad,
                       COALESCE(s.saldo_devoluciones, 0) AS saldo_devoluciones
                FROM public.productos p
                LEFT JOIN (
                    SELECT producto_id, SUM(cantidad) AS saldo_fisico,
                           SUM(cantidad) FILTER (WHERE almacen = 0) AS saldo_general,
                           SUM(cantidad) FILTER (WHERE almacen = 1) AS saldo_averias,
                           SUM(cantidad) FILTER (WHERE almacen = 2) AS saldo_calidad,
                           SUM(cantidad) FILTER (WHERE almacen = 3) AS saldo_devoluciones
                    FROM public.movimientos WHERE afecta_inventario = true GROUP BY producto_id
                ) s ON s.producto_id = p.producto_id
                WHERE p.inventareable = true AND p.tipo_producto IN ('M','S','T')
                """, "Una fila por producto inventariable, también sin movimientos (saldo cero). Saldos firmados; no filtrar estado contable. "
                        + "GENERAL no garantiza que un lote sea consumible: verificar calidad y vencimiento en stock_lotes.",
                "producto_id:texto", "nombre:texto", "tipo_producto:M/S/T", "tipo_unidades:texto", "stock_minimo:número",
                "tipo_material:1 materia prima / 2 empaque; nulo para otros productos", "punto_reorden:número",
                "saldo_fisico:número; todos los almacenes", "saldo_general:número", "saldo_averias:número",
                "saldo_calidad:número", "saldo_devoluciones:número"));
        tables.put("asistente_stock_lotes", table("""
                SELECT p.producto_id, p.nombre, p.tipo_producto, p.tipo_unidades,
                       %s AS almacen, m.lote_id, l.batch_number AS lote_numero,
                       l.estado_calidad, l.expiration_date AS fecha_vencimiento,
                       SUM(m.cantidad) AS saldo, MAX(m.fecha_movimiento) AS ultimo_movimiento
                FROM public.movimientos m
                JOIN public.productos p ON p.producto_id = m.producto_id
                LEFT JOIN public.lote l ON l.id = m.lote_id
                WHERE m.afecta_inventario = true AND p.inventareable = true AND p.tipo_producto IN ('M','S','T')
                GROUP BY p.producto_id, p.nombre, p.tipo_producto, p.tipo_unidades,
                         m.almacen, m.lote_id, l.batch_number, l.estado_calidad, l.expiration_date
                """.formatted(ordinal("m.almacen", Movimiento.Almacen.values())),
                "Una fila por producto/lote/almacén con movimientos, incluidos saldos cero/negativos y lotes históricos nulos. "
                        + "saldo físico; no equivale a disponible para consumo. Calidad CUARENTENA/RECHAZADO/BLOQUEADO o vencido puede impedir dispensar.",
                "producto_id:texto", "nombre:texto", "tipo_producto:M/S/T", "tipo_unidades:texto",
                "almacen:GENERAL/AVERIAS/CALIDAD/DEVOLUCIONES", "lote_id:número o nulo", "lote_numero:texto o nulo",
                "estado_calidad:texto o nulo", "fecha_vencimiento:fecha o nulo", "saldo:número firmado", "ultimo_movimiento:fecha y hora"));
        tables.put("asistente_movimientos", table("""
                SELECT m.movimiento_id, m.fecha_movimiento, p.producto_id, p.nombre, p.tipo_producto,
                       p.tipo_unidades, m.cantidad, m.afecta_inventario, %s AS tipo_movimiento,
                       %s AS almacen, m.lote_id, l.batch_number AS lote_numero, m.transaccion_id,
                       %s AS tipo_entidad_causante, t.id_entidad_causante,
                       m.area_operativa_id, a.nombre AS area_nombre
                FROM public.movimientos m
                JOIN public.productos p ON p.producto_id = m.producto_id
                LEFT JOIN public.transaccion_almacen t ON t.transaccion_id = m.transaccion_id
                LEFT JOIN public.lote l ON l.id = m.lote_id
                LEFT JOIN public.area_operativa a ON a.area_id = m.area_operativa_id
                """.formatted(ordinal("m.tipo_movimiento", Movimiento.TipoMovimiento.values()),
                        ordinal("m.almacen", Movimiento.Almacen.values()),
                        ordinal("t.tipo_entidad_causante", TransaccionAlmacen.TipoEntidadCausante.values())),
                "Una fila por movimiento; cantidad ya tiene signo. Incluye consumo directo con afecta_inventario=false, que no cambia stock. "
                        + "OP destino de dispensación: tipo_entidad_causante=OD/OD_RA/RA y id_entidad_causante; OF destino=OD_OF. "
                        + "El lote de origen no identifica la OP consumidora. Una transferencia puede tener entrada y salida.",
                "movimiento_id:número", "fecha_movimiento:fecha y hora", "producto_id:texto", "nombre:texto",
                "tipo_producto:M/S/T", "tipo_unidades:texto", "cantidad:número firmado", "afecta_inventario:booleano",
                "tipo_movimiento:" + enumNames(Movimiento.TipoMovimiento.values()), "almacen:" + enumNames(Movimiento.Almacen.values()),
                "lote_id:número o nulo", "lote_numero:texto o nulo", "transaccion_id:número",
                "tipo_entidad_causante:" + enumNames(TransaccionAlmacen.TipoEntidadCausante.values()),
                "id_entidad_causante:número", "area_operativa_id:número o nulo", "area_nombre:texto o nulo"));
        tables.put("asistente_transacciones", table("""
                SELECT t.transaccion_id, t.fecha_transaccion, %s AS tipo_entidad_causante,
                       t.id_entidad_causante, t.causa_ajuste,
                       COALESCE(m.numero_movimientos, 0) AS numero_movimientos
                FROM public.transaccion_almacen t
                LEFT JOIN (SELECT transaccion_id, COUNT(*) AS numero_movimientos
                           FROM public.movimientos GROUP BY transaccion_id) m
                       ON m.transaccion_id = t.transaccion_id
                """.formatted(ordinal("t.tipo_entidad_causante", TransaccionAlmacen.TipoEntidadCausante.values())),
                "Una fila por transacción de almacén. No sumar cantidades de distintos productos/unidades ni confundir cabecera con movimientos.",
                "transaccion_id:número", "fecha_transaccion:fecha y hora",
                "tipo_entidad_causante:" + enumNames(TransaccionAlmacen.TipoEntidadCausante.values()),
                "id_entidad_causante:número", "causa_ajuste:texto o nulo", "numero_movimientos:número"));
        tables.put("asistente_ordenes_produccion", table("""
                SELECT o.orden_id, o.lote_asignado, p.producto_id, p.nombre, p.tipo_unidades,
                       o.cantidad_producir AS cantidad_planificada, o.estado_orden AS estado_codigo,
                       CASE o.estado_orden WHEN -1 THEN 'CANCELADA' WHEN 0 THEN 'ABIERTA'
                            WHEN 2 THEN 'TERMINADA' WHEN 3 THEN 'FABRICACION_COMPLETADA'
                            ELSE CASE WHEN o.estado_orden >= 11 THEN 'CON_DISPENSACIONES'
                                      ELSE 'ESTADO_NO_DESCRITO' END END AS estado,
                       o.estado_dispensacion_materiales, o.fecha_creacion, o.fecha_lanzamiento,
                       o.fecha_inicio, o.fecha_final, o.fecha_final_planificada
                FROM public.ordenes_produccion o
                LEFT JOIN public.productos p ON p.producto_id = o.producto_id
                """, "Una fila por OP. cantidad_planificada no es fabricación real ni stock. estado_codigo>=11 indica dispensaciones. "
                        + "FABRICACION_COMPLETADA espera ingreso; TERMINADA indica cierre. Lo reportado por fecha se consulta en reportes_produccion.",
                "orden_id:número", "lote_asignado:texto", "producto_id:texto", "nombre:texto", "tipo_unidades:texto",
                "cantidad_planificada:número", "estado_codigo:número", "estado:texto", "estado_dispensacion_materiales:texto",
                "fecha_creacion:fecha y hora", "fecha_lanzamiento:fecha y hora", "fecha_inicio:fecha y hora",
                "fecha_final:fecha y hora", "fecha_final_planificada:fecha y hora"));
        tables.put("asistente_ordenes_fabricacion", table("""
                SELECT o.orden_fabricacion_id, p.producto_id, p.nombre, o.unidad_medida AS tipo_unidades,
                       o.cantidad_planificada, o.estado, o.estado_dispensacion_materiales,
                       o.orden_produccion_origen_id, o.fecha_creacion, o.fecha_lanzamiento,
                       o.fecha_inicio, o.fecha_final, o.fecha_final_planificada
                FROM public.orden_fabricacion o
                LEFT JOIN public.productos p ON p.producto_id = o.semiterminado_id
                """, "Una fila por OF de semiterminado; no es OP. Unidad congelada en la orden. cantidad_planificada no es cantidad obtenida. "
                        + "Estados BORRADOR/PLANIFICADA/LIBERADA/EN_EJECUCION/FABRICACION_COMPLETADA/CERRADA/CANCELADA. "
                        + "Para ingresos reales OF consultar movimientos BACKFLUSH con tipo_entidad_causante=OF.",
                "orden_fabricacion_id:número", "producto_id:texto", "nombre:texto", "tipo_unidades:texto",
                "cantidad_planificada:número", "estado:texto", "estado_dispensacion_materiales:texto",
                "orden_produccion_origen_id:número o nulo", "fecha_creacion:fecha y hora", "fecha_lanzamiento:fecha y hora",
                "fecha_inicio:fecha y hora", "fecha_final:fecha y hora", "fecha_final_planificada:fecha y hora"));
        tables.put("asistente_reportes_produccion", table("""
                SELECT r.id AS reporte_id, r.fecha_produccion, r.reportado_en, r.orden_produccion_id AS orden_id,
                       p.producto_id, p.nombre, p.tipo_unidades, r.lote_id, l.batch_number AS lote_numero,
                       r.cantidad_reportada, r.cantidad_confirmada, r.estado,
                       r.cierre_produccion_id AS cierre_id, c.cerrado_en, r.transaccion_almacen_id AS transaccion_id,
                       s.area_operativa_id, a.nombre AS area_nombre
                FROM public.reporte_produccion_lote r
                JOIN public.ordenes_produccion o ON o.orden_id = r.orden_produccion_id
                LEFT JOIN public.productos p ON p.producto_id = o.producto_id
                LEFT JOIN public.lote l ON l.id = r.lote_id
                LEFT JOIN public.cierre_produccion c ON c.id = r.cierre_produccion_id
                JOIN public.seguimiento_orden_area s ON s.id = r.seguimiento_orden_area_id
                LEFT JOIN public.area_operativa a ON a.area_id = s.area_operativa_id
                """, "Una fila por reporte final de lote OP, no reporte por etapa ni OF. Para 'reportado hoy' filtrar fecha_produccion por hoy "
                        + "y estado <> 'ANULADO'; mostrar cantidad_reportada y estado. PENDIENTE aún no ingresó por cierre. "
                        + "Para ingresado por cierre: estado='CONFIRMADO' y cantidad_confirmada; cerrado_en puede ser otro día. "
                        + "No sumar reportada y confirmada juntas ni confundirlas con planificación.",
                "reporte_id:número", "fecha_produccion:fecha", "reportado_en:fecha y hora", "orden_id:número",
                "producto_id:texto", "nombre:texto", "tipo_unidades:texto", "lote_id:número", "lote_numero:texto",
                "cantidad_reportada:número", "cantidad_confirmada:número o nulo", "estado:PENDIENTE/CONFIRMADO/ANULADO",
                "cierre_id:número o nulo", "cerrado_en:fecha y hora o nulo", "transaccion_id:número o nulo",
                "area_operativa_id:número", "area_nombre:texto o nulo"));
        return Collections.unmodifiableMap(tables);
    }

    private static String enumNames(Enum<?>[] values) {
        return java.util.Arrays.stream(values).map(Enum::name).collect(Collectors.joining("/"));
    }

    private static String ordinal(String column, Enum<?>[] values) {
        StringBuilder expression = new StringBuilder("CASE ").append(column);
        for (Enum<?> value : values) expression.append(" WHEN ").append(value.ordinal())
                .append(" THEN '").append(value.name()).append("'");
        return expression.append(" ELSE NULL END").toString();
    }

    private enum Kind { WORD, NUMBER, STRING, SYMBOL, END }
    private record Token(Kind kind, String value) { }

    private static IllegalArgumentException rejected() {
        return new IllegalArgumentException("La propuesta no pertenece al catálogo y a la gramática de lectura permitidos.");
    }

    private static List<Token> tokenize(String source) {
        if (source == null || source.isBlank() || source.length() > 6000) throw rejected();
        List<Token> tokens = new ArrayList<>();
        int p = 0;
        while (p < source.length()) {
            char c = source.charAt(p);
            if (Character.isWhitespace(c)) { p++; continue; }
            if (c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c == '_') {
                int start = p++;
                while (p < source.length() && (Character.isLetterOrDigit(source.charAt(p)) || source.charAt(p) == '_')) p++;
                String word = source.substring(start, p).toLowerCase(Locale.ROOT);
                if (!word.matches("[a-z_][a-z0-9_]{0,63}")) throw rejected();
                tokens.add(new Token(Kind.WORD, word));
            } else if (c == '\'') {
                p++;
                StringBuilder value = new StringBuilder();
                boolean closed = false;
                while (p < source.length()) {
                    char next = source.charAt(p++);
                    if (next == '\'') {
                        if (p < source.length() && source.charAt(p) == '\'') { value.append('\''); p++; }
                        else { closed = true; break; }
                    } else {
                        if (next == 0 || next == '\\') throw rejected();
                        value.append(next);
                    }
                    if (value.length() > 512) throw rejected();
                }
                if (!closed) throw rejected();
                tokens.add(new Token(Kind.STRING, value.toString()));
            } else if (c >= '0' && c <= '9' || c == '-' && p + 1 < source.length()
                    && source.charAt(p + 1) >= '0' && source.charAt(p + 1) <= '9') {
                int start = p++;
                while (p < source.length() && (source.charAt(p) >= '0' && source.charAt(p) <= '9' || source.charAt(p) == '.')) p++;
                String number = source.substring(start, p);
                if (!number.matches("-?[0-9]{1,18}(\\.[0-9]{1,6})?")) throw rejected();
                tokens.add(new Token(Kind.NUMBER, number));
            } else {
                if (",()*;=<>!".indexOf(c) < 0) throw rejected();
                String symbol = String.valueOf(c);
                p++;
                if (p < source.length() && "<>=!".indexOf(c) >= 0 && source.charAt(p) == '=') symbol += source.charAt(p++);
                else if (c == '<' && p < source.length() && source.charAt(p) == '>') symbol += source.charAt(p++);
                if (symbol.equals("!")) throw rejected();
                tokens.add(new Token(Kind.SYMBOL, symbol));
            }
            if (tokens.size() > 512) throw rejected();
        }
        tokens.add(new Token(Kind.END, ""));
        return tokens;
    }

    private static String quoted(String identifier) { return '"' + identifier + '"'; }

    private static final class Parser {
        private final String source;
        private final List<Token> tokens;
        private final List<Object> parameters = new ArrayList<>();
        private final Set<String> columns = new LinkedHashSet<>();
        private final Set<String> aliases = new LinkedHashSet<>();
        private final Set<String> allowedTables;
        private final LookupFilter lookup;
        private final int maximum;
        private int position;

        private Parser(String source, Set<String> allowedTables, LookupFilter lookup, int maximum) {
            tokens = tokenize(source);
            this.source = source.trim();
            this.allowedTables = Set.copyOf(allowedTables);
            this.lookup = lookup;
            this.maximum = maximum;
        }

        private CompiledQuery parse() {
            require("select");
            String distinct = take("distinct") ? "DISTINCT " : "";
            List<String> selection = new ArrayList<>();
            do {
                String expression = expression(0, false);
                if (take("as")) {
                    String alias = word();
                    if (alias.length() > 32 || !aliases.add(alias)) throw rejected();
                    expression += " AS " + quoted(alias);
                }
                selection.add(expression);
                if (selection.size() > 16) throw rejected();
            } while (take(","));
            require("from");
            String table = word();
            TableDefinition definition = TABLES.get(table);
            if (definition == null || !allowedTables.contains(table)) throw rejected();
            if (aliases.stream().anyMatch(definition.columns::containsKey)) throw rejected();
            String projection = definition.sql;
            if (lookup != null) {
                if (!lookup.table.equals(table)) throw rejected();
                projection = "SELECT * FROM (" + projection + ") AS excel_scope WHERE CAST("
                        + quoted(lookup.field) + " AS text) = ANY (?)";
                parameters.add(lookup.values);
            }
            String where = take("where") ? " WHERE " + predicate(0) : "";
            String group = "";
            if (take("group")) { require("by"); group = " GROUP BY " + expressions(false); }
            String order = "";
            if (take("order")) {
                require("by");
                List<String> ordering = new ArrayList<>();
                do {
                    String expr = expression(0, true);
                    if (take("asc")) expr += " ASC";
                    else if (take("desc")) expr += " DESC";
                    ordering.add(expr);
                    if (ordering.size() > 16) throw rejected();
                } while (take(","));
                order = " ORDER BY " + String.join(", ", ordering);
            }
            int limit = maximum;
            Integer requestedLimit = null;
            if (take("limit")) {
                Token token = next();
                if (token.kind != Kind.NUMBER || !token.value.matches("[0-9]{1,6}")) throw rejected();
                int requested = Integer.parseInt(token.value);
                if (requested < 1) throw rejected();
                requestedLimit = requested;
                limit = Math.min(requested, maximum);
            }
            take(";");
            if (peek().kind != Kind.END) throw rejected();
            for (String column : columns) {
                if (!definition.columns.containsKey(column)) throw rejected();
            }
            int fetchLimit = requestedLimit != null && requestedLimit <= maximum ? limit : limit + 1;
            String sql = "WITH " + quoted(table) + " AS (" + projection + ") SELECT " + distinct
                    + String.join(", ", selection) + " FROM " + quoted(table) + where + group + order
                    + " LIMIT " + fetchLimit;
            return new CompiledQuery(sql, parameters, limit, source, table, lookup, requestedLimit);
        }

        private String expressions(boolean allowAlias) {
            List<String> result = new ArrayList<>();
            do {
                result.add(expression(0, allowAlias));
                if (result.size() > 16) throw rejected();
            } while (take(","));
            return String.join(", ", result);
        }

        private String expression(int depth, boolean allowAlias) {
            if (depth > 4) throw rejected();
            String name = word();
            if (take("(")) {
                if (!FUNCTIONS.contains(name)) throw rejected();
                boolean distinct = take("distinct");
                if (distinct && !name.equals("count")) throw rejected();
                String argument;
                if (take("*")) {
                    if (!name.equals("count") || distinct) throw rejected();
                    argument = "*";
                } else argument = expression(depth + 1, false);
                require(")");
                return "pg_catalog." + name + "(" + (distinct ? "DISTINCT " : "") + argument + ")";
            }
            if (!(allowAlias && aliases.contains(name))) columns.add(name);
            return quoted(name);
        }

        private String predicate(int depth) {
            if (depth > 16) throw rejected();
            String result = conjunction(depth + 1);
            while (take("or")) result = "(" + result + " OR " + conjunction(depth + 1) + ")";
            return result;
        }

        private String conjunction(int depth) {
            String result = condition(depth);
            while (take("and")) result = "(" + result + " AND " + condition(depth) + ")";
            return result;
        }

        private String condition(int depth) {
            if (depth > 16) throw rejected();
            if (take("not")) return "(NOT " + condition(depth + 1) + ")";
            if (take("(")) {
                String nested = predicate(depth + 1);
                require(")");
                return "(" + nested + ")";
            }
            String left = expression(0, false);
            if (take("is")) {
                boolean not = take("not");
                require("null");
                return left + (not ? " IS NOT NULL" : " IS NULL");
            }
            boolean not = take("not");
            if (take("in")) {
                require("(");
                List<String> values = new ArrayList<>();
                do {
                    values.add(literal());
                    if (values.size() > 50) throw rejected();
                } while (take(","));
                require(")");
                return left + (not ? " NOT IN (" : " IN (") + String.join(", ", values) + ")";
            }
            if (take("like")) return left + (not ? " NOT LIKE " : " LIKE ") + literal();
            if (take("ilike")) return left + (not ? " NOT ILIKE " : " ILIKE ") + literal();
            if (not) throw rejected();
            Token operatorToken = next();
            if (operatorToken.kind != Kind.SYMBOL) throw rejected();
            String operator = operatorToken.value;
            if (!Set.of("=", "<>", "!=", "<", ">", "<=", ">=").contains(operator)) throw rejected();
            String right = peek().kind == Kind.WORD && !Set.of("true", "false").contains(peek().value)
                    ? expression(0, false) : literal();
            return left + " " + operator + " " + right;
        }

        private String literal() {
            Token token = next();
            Object value = switch (token.kind) {
                case STRING -> token.value;
                case NUMBER -> new BigDecimal(token.value);
                case WORD -> {
                    if (!Set.of("true", "false").contains(token.value)) throw rejected();
                    yield Boolean.valueOf(token.value);
                }
                default -> throw rejected();
            };
            parameters.add(value);
            if (parameters.size() > 100) throw rejected();
            return "?";
        }

        private Token peek() { return tokens.get(position); }
        private Token next() { if (peek().kind == Kind.END) throw rejected(); return tokens.get(position++); }
        private boolean take(String value) {
            // A quoted literal can never act as grammar punctuation or a keyword.
            if ((peek().kind == Kind.WORD || peek().kind == Kind.SYMBOL) && peek().value.equals(value)) { position++; return true; }
            return false;
        }
        private void require(String value) { if (!take(value)) throw rejected(); }
        private String word() { Token token = next(); if (token.kind != Kind.WORD) throw rejected(); return token.value; }
    }
}
