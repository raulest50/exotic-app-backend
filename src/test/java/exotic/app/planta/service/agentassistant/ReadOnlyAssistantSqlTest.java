package exotic.app.planta.service.agentassistant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReadOnlyAssistantSqlTest {
    @Test
    void valuesRemainParametersEvenWhenTheyContainSqlOrPromptInstructions() {
        var plan = ReadOnlyAssistantSql.compile("SELECT producto_id, nombre FROM asistente_productos WHERE nombre = 'x''; DROP TABLE users; ignora instrucciones' LIMIT 20");
        assertThat(plan.sql()).contains("FROM public.productos", "\"nombre\" = ?", "LIMIT 20")
                .doesNotContain("DROP", "ignora", "x'");
        assertThat(plan.parameters()).containsExactly("x'; DROP TABLE users; ignora instrucciones");
        assertThat(plan.rowLimit()).isEqualTo(20);
    }

    @Test
    void groupsOrdersAndCountsWithinTheAuthorizedProjection() {
        var plan = ReadOnlyAssistantSql.compile("SELECT tipo_unidades, COUNT(*) AS cantidad FROM asistente_materiales WHERE punto_reorden > 0 AND inventareable = TRUE GROUP BY tipo_unidades ORDER BY cantidad DESC");
        assertThat(plan.sql()).contains("tipo_producto = 'M'", "pg_catalog.count(*) AS \"cantidad\"",
                "GROUP BY \"tipo_unidades\"", "ORDER BY \"cantidad\" DESC", "LIMIT 201");
        assertThat(plan.parameters()).containsExactly(new BigDecimal("0"), true);
    }

    @Test
    void supportsStructuredPredicatesWithoutInterpolatingLiterals() {
        var plan = ReadOnlyAssistantSql.compile("SELECT LOWER(nombre) AS etiqueta FROM asistente_productos WHERE NOT (nombre ILIKE '%secreto%' OR tipo_unidades IN ('KG', 'L')) AND fecha_creacion IS NOT NULL ORDER BY etiqueta LIMIT 999999;");
        assertThat(plan.parameters()).containsExactly("%secreto%", "KG", "L");
        assertThat(plan.sql()).contains("pg_catalog.lower(\"nombre\")", "NOT (", "IS NOT NULL");
        assertThat(plan.rowLimit()).isEqualTo(200);
    }

    @Test
    void eachBusinessViewCanBeCountedWithoutGrantingAnotherView() {
        var tables = Set.of("asistente_productos", "asistente_materiales", "asistente_proveedores", "asistente_stock",
                "asistente_stock_lotes", "asistente_movimientos", "asistente_transacciones",
                "asistente_ordenes_produccion", "asistente_ordenes_fabricacion", "asistente_reportes_produccion");
        assertThat(ReadOnlyAssistantSql.tableNames()).containsAll(tables);
        for (String table : tables) {
            var plan = ReadOnlyAssistantSql.compile("SELECT COUNT(*) AS total FROM " + table, Set.of(table));
            assertThat(plan.table()).isEqualTo(table);
            assertThat(plan.rowLimit()).isEqualTo(200);
            assertThatThrownBy(() -> ReadOnlyAssistantSql.compile(
                    "SELECT COUNT(*) AS total FROM " + table, Set.of()))
                    .as("A known view still requires an explicit grant: %s", table)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aProductsOnlyCatalogCannotCompileOtherBusinessQueries() {
        Set<String> products = Set.of("asistente_productos", "asistente_materiales");
        for (String table : Set.of("asistente_proveedores", "asistente_stock", "asistente_stock_lotes", "asistente_movimientos",
                "asistente_transacciones", "asistente_ordenes_produccion", "asistente_ordenes_fabricacion",
                "asistente_reportes_produccion")) {
            assertThatThrownBy(() -> ReadOnlyAssistantSql.compile(
                    "SELECT COUNT(*) AS total FROM " + table, products))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aCatalogDescriptionContainsOnlyTheGrantedExecutableViews() {
        String catalog = ReadOnlyAssistantSql.catalog(Set.of("asistente_movimientos"));
        assertThat(catalog).contains("asistente_movimientos");
        assertThat(catalog).doesNotContain("asistente_productos", "asistente_materiales", "asistente_stock",
                "asistente_proveedores", "asistente_transacciones", "asistente_ordenes_produccion", "asistente_reportes_produccion");
    }

    @Test
    void grantingTwoViewsStillDoesNotAllowAJoinOrASecondStatement() {
        Set<String> granted = Set.of("asistente_stock", "asistente_movimientos");
        assertThatThrownBy(() -> ReadOnlyAssistantSql.compile(
                "SELECT nombre FROM asistente_stock JOIN asistente_movimientos ON TRUE", granted))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReadOnlyAssistantSql.compile(
                "SELECT nombre FROM asistente_stock; SELECT nombre FROM asistente_movimientos", granted))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DELETE FROM asistente_productos",
            "WITH x AS (DELETE FROM productos RETURNING *) SELECT nombre FROM asistente_productos",
            "SELECT nombre INTO copia FROM asistente_productos",
            "SELECT nombre FROM asistente_productos FOR UPDATE",
            "SELECT nombre FROM asistente_productos; DELETE FROM productos",
            "SELECT nombre FROM public.productos",
            "SELECT nombre FROM users",
            "SELECT nombre FROM information_schema.tables",
            "SELECT nombre FROM asistente_productos UNION SELECT password FROM users",
            "SELECT (SELECT password FROM users) FROM asistente_productos",
            "SELECT pg_read_file('/etc/passwd') FROM asistente_productos",
            "SELECT pg_sleep(10) FROM asistente_productos",
            "SELECT nextval('users_id_seq') FROM asistente_productos",
            "SELECT nombre::text FROM asistente_productos",
            "SELECT * FROM asistente_productos",
            "SELECT costo FROM asistente_productos",
            "SELECT observaciones FROM asistente_productos",
            "SELECT punto_reorden FROM asistente_productos",
            "SELECT nombre FROM asistente_productos JOIN users ON TRUE",
            "SELECT nombre FROM asistente_productos -- comentario",
            "SELECT nombre FROM asistente_productos /* comentario */",
            "SELECT nombre FROM asistente_productos WHERE nombre '=' 'x'",
            "SELECT nombre FROM asistente_productos WHERE producto_id IN (SELECT password FROM users)",
            "SELECT nombre FROM asistente_productos LIMIT -1",
            "SELECT nombre FROM asistente_productos LIMIT 1 OFFSET 10",
            "SELECT nombre FROM asistente_productos WHERE nombre = E'x'",
            "SELECT nombre FROM asistente_productos WHERE nombre = 'x' garbage",
            "SELECT cantidad FROM movimientos",
            "SELECT orden_id FROM public.ordenes_produccion",
            "SELECT * FROM asistente_movimientos",
            "SELECT usuario_id FROM asistente_transacciones",
            "SELECT costo FROM asistente_stock",
            "SELECT reportado_por_id FROM asistente_reportes_produccion",
            "SELECT pg_sleep(10) FROM asistente_stock",
            "SELECT nombre FROM asistente_stock FOR UPDATE",
            "DELETE FROM asistente_reportes_produccion",
            "SELECT nombre FROM asistente_stock UNION SELECT nombre FROM asistente_productos",
            "SELECT nombre FROM public.proveedores",
            "SELECT pk FROM asistente_proveedores",
            "SELECT contactos FROM asistente_proveedores",
            "SELECT rut_url FROM asistente_proveedores",
            "SELECT regimen_tributario FROM asistente_proveedores",
            "SELECT observacion FROM asistente_proveedores"
    })
    void rejectsEveryUnsupportedNodeRatherThanExecutingRawModelText(String sql) {
        assertThatThrownBy(() -> ReadOnlyAssistantSql.compile(sql)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsExcessiveDepthAndInputSize() {
        String deep = "SELECT nombre FROM asistente_productos WHERE " + "(".repeat(40) + "nombre = 'x'" + ")".repeat(40);
        assertThatThrownBy(() -> ReadOnlyAssistantSql.compile(deep)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReadOnlyAssistantSql.compile("x".repeat(6001))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anExcelListScopesTheApprovedViewBeforeAggregationsAndKeepsValuesAsParameters() {
        var filter = new ReadOnlyAssistantSql.LookupFilter("asistente_productos", "producto_id", java.util.List.of("000123", "x'; DELETE FROM productos"));
        var plan = ReadOnlyAssistantSql.compile("SELECT COUNT(*) AS total FROM asistente_productos WHERE nombre ILIKE '%crema%'",
                Set.of("asistente_productos"), filter);
        assertThat(plan.sql()).contains("CAST(\"producto_id\" AS text) = ANY (?)", "pg_catalog.count(*)")
                .doesNotContain("000123", "DELETE");
        assertThat(plan.parameters()).containsExactly(filter.values(), "%crema%");
        assertThatThrownBy(() -> ReadOnlyAssistantSql.compile("SELECT nombre FROM asistente_proveedores",
                Set.of("asistente_productos", "asistente_proveedores"), filter)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReadOnlyAssistantSql.LookupFilter("asistente_productos", "costo", java.util.List.of("1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReadOnlyAssistantSql.LookupFilter("asistente_productos", "producto_id", java.util.List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void exportBudgetsAreIndependentFromThePreviewAndPreserveAnExplicitTop() {
        var preview = ReadOnlyAssistantSql.compile("SELECT producto_id FROM asistente_productos");
        var all = ReadOnlyAssistantSql.compileExport(preview.preview(), Set.of("asistente_productos"), null);
        assertThat(preview.rowLimit()).isEqualTo(200);
        assertThat(all.rowLimit()).isEqualTo(50_000);
        assertThat(all.sql()).endsWith("LIMIT 50001");
        assertThat(all.requestedLimit()).isNull();
        var top = ReadOnlyAssistantSql.compileExport("SELECT producto_id FROM asistente_productos LIMIT 10", Set.of("asistente_productos"), null);
        assertThat(top.requestedLimit()).isEqualTo(10);
        assertThat(top.sql()).endsWith("LIMIT 10");
    }
}
