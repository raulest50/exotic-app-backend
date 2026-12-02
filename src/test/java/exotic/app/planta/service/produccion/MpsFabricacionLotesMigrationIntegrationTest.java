package exotic.app.planta.service.produccion;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Date;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Ejecuta el SQL de adopción real sobre un esquema mínimo previo, exclusivamente
 * dentro de PostgreSQL efímero. Comprueba DDL y preservación de datos; no sustituye
 * la validación de todos los mappings Hibernate ni el workflow operativo completo.
 */
@Testcontainers(disabledWithoutDocker = true)
class MpsFabricacionLotesMigrationIntegrationTest {
    @Container private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18.1");
    private static final String MIGRATION = "db/migration/V137__mps_of_lotes_entrega.sql";
    @TempDir private Path migrations;
    private JdbcTemplate jdbc;
    private DriverManagerDataSource dataSource;

    @BeforeEach
    void prepararEsquemaAnteriorAislado() throws Exception {
        String schema = "mps_lotes_" + UUID.randomUUID().toString().replace("-", "");
        var admin = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        new JdbcTemplate(admin).execute("CREATE SCHEMA " + schema);
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Properties properties = new Properties(); properties.setProperty("currentSchema", schema);
        dataSource.setConnectionProperties(properties);
        jdbc = new JdbcTemplate(dataSource);
        Files.writeString(migrations.resolve("V1__fixture_previo.sql"), """
            CREATE TABLE productos (
                producto_id VARCHAR(255) PRIMARY KEY, tipo_producto VARCHAR(1) NOT NULL,
                lote_size_of NUMERIC(18,4)
            );
            CREATE TABLE mps_fabricacion_semanal (
                id BIGINT PRIMARY KEY, week_start_date DATE NOT NULL UNIQUE,
                estado VARCHAR(20) NOT NULL, version BIGINT NOT NULL DEFAULT 3,
                revision_numero INTEGER NOT NULL DEFAULT 4,
                creado_en TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                actualizado_en TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                creado_por VARCHAR(255) NOT NULL DEFAULT 'fixture',
                actualizado_por VARCHAR(255) NOT NULL DEFAULT 'fixture',
                aprobado_por_username VARCHAR(100), fecha_aprobacion TIMESTAMP,
                emitido_por_username VARCHAR(100), fecha_emision TIMESTAMP
            );
            CREATE TABLE mps_fabricacion_detalle (
                id BIGINT PRIMARY KEY,
                mps_id BIGINT NOT NULL REFERENCES mps_fabricacion_semanal(id),
                semiterminado_id VARCHAR(255) NOT NULL REFERENCES productos(producto_id),
                cantidad NUMERIC(18,4) NOT NULL,
                unidad_medida VARCHAR(20) NOT NULL,
                fecha_inicio TIMESTAMP NOT NULL, fecha_final TIMESTAMP NOT NULL,
                observaciones VARCHAR(2000), posicion INTEGER NOT NULL,
                estado VARCHAR(20) NOT NULL DEFAULT 'ACTIVO'
            );
            CREATE TABLE orden_fabricacion (
                orden_fabricacion_id BIGINT PRIMARY KEY,
                mps_fabricacion_detalle_id BIGINT UNIQUE REFERENCES mps_fabricacion_detalle(id) ON DELETE RESTRICT,
                estado VARCHAR(30) NOT NULL
            );
            CREATE TABLE mps_fabricacion_observacion (
                observacion_id BIGINT PRIMARY KEY,
                mps_id BIGINT NOT NULL REFERENCES mps_fabricacion_semanal(id) ON DELETE RESTRICT,
                mensaje TEXT NOT NULL, estado VARCHAR(20) NOT NULL DEFAULT 'ABIERTA'
            );
            """
        );
        try (InputStream input = Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream(MIGRATION), MIGRATION)) {
            // Se conserva exactamente el SQL de producción; solo cambia su número en el fixture aislado.
            Files.copy(input, migrations.resolve("V2__adopcion_lotes_entrega.sql"));
        }
        flyway("1").migrate();
        jdbc.update("INSERT INTO productos(producto_id,tipo_producto,lote_size_of) VALUES ('S1','S',2.5000),('T1','T',NULL)");
        for (int id = 1; id <= 4; id++) {
            String estado = id == 2 ? "APROBADO" : id == 3 ? "CERRADO" : "BORRADOR";
            jdbc.update("INSERT INTO mps_fabricacion_semanal(id,week_start_date,estado) VALUES (?, DATE '2026-12-07' + (? * 7), ?)", id, id - 1, estado);
            jdbc.update("INSERT INTO mps_fabricacion_detalle(id,mps_id,semiterminado_id,cantidad,unidad_medida,fecha_inicio,fecha_final,observaciones,posicion) VALUES (?,?,'S1',60.1256,'KG',TIMESTAMP '2026-12-06 08:00:00',TIMESTAMP '2026-12-15 16:00:00','Cantidad histórica',0)", 10 + id, id);
            jdbc.update("INSERT INTO mps_fabricacion_observacion(observacion_id,mps_id,mensaje) VALUES (?,?,'Conservar relación con revisión original')", 20 + id, id);
        }
        jdbc.update("INSERT INTO orden_fabricacion VALUES (102,12,'PLANIFICADA'),(103,13,'CERRADA'),(104,14,'CANCELADA')");
    }

    @Test
    void reiniciaSoloBorradorSinOfYConservaAprobadosEmitidosYOfCancelada() {
        flyway("2").migrate();
        assertEquals("LOTES_ENTREGA", modelo(1));
        assertEquals(4L, jdbc.queryForObject("SELECT version FROM mps_fabricacion_semanal WHERE id=1", Long.class));
        assertEquals(5, jdbc.queryForObject("SELECT revision_numero FROM mps_fabricacion_semanal WHERE id=1", Integer.class));
        assertEquals(0, contar("mps_fabricacion_detalle", "mps_id=1"));
        assertEquals(0, contar("mps_fabricacion_observacion", "mps_id=1"));
        for (int id : new int[] {2, 3, 4}) {
            assertEquals("LEGADO_INICIO", modelo(id));
            assertEquals(3L, jdbc.queryForObject("SELECT version FROM mps_fabricacion_semanal WHERE id=?", Long.class, id));
            assertEquals(4, jdbc.queryForObject("SELECT revision_numero FROM mps_fabricacion_semanal WHERE id=?", Integer.class, id));
            assertEquals(new BigDecimal("60.1256"), jdbc.queryForObject("SELECT cantidad FROM mps_fabricacion_detalle WHERE mps_id=?", BigDecimal.class, id));
            assertEquals("Cantidad histórica", jdbc.queryForObject("SELECT observaciones FROM mps_fabricacion_detalle WHERE mps_id=?", String.class, id));
            assertEquals(1, contar("mps_fabricacion_observacion", "mps_id=" + id));
        }
        assertEquals(3, contar("orden_fabricacion", "1=1"));
        assertEquals("CANCELADA", jdbc.queryForObject("SELECT estado FROM orden_fabricacion WHERE orden_fabricacion_id=104", String.class));
        assertNull(jdbc.queryForObject("SELECT tiempo_dias_fabricacion_of FROM productos WHERE producto_id='S1'", Integer.class));
        assertEquals(0, flyway("2").migrate().migrationsExecuted);
    }

    @Test
    void nuevasRestriccionesProtegenNominalTotalOrdinalPadreYRelacionUnicaConOf() {
        flyway("2").migrate();
        jdbc.update("INSERT INTO mps_fabricacion_item(id,mps_id,semiterminado_id,semiterminado_nombre,unidad_medida,fecha_entrega,lote_size_aplicado,tiempo_dias_fabricacion_aplicado,numero_lotes,cantidad_total,posicion) VALUES (100,1,'S1','Base','KG',DATE '2026-12-07',2.5000,1,3,7.5000,0)");
        jdbc.update("INSERT INTO mps_fabricacion_detalle(id,mps_id,semiterminado_id,cantidad,unidad_medida,fecha_inicio,fecha_final,posicion,item_id,lote_ordinal) VALUES (200,1,'S1',2.5000,'KG',TIMESTAMP '2026-12-06 00:00:00',TIMESTAMP '2026-12-07 00:00:00',0,100,1)");
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE mps_fabricacion_item SET cantidad_total=7.4 WHERE id=100"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE mps_fabricacion_item SET fecha_entrega=DATE '2026-12-06' WHERE id=100"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE mps_fabricacion_detalle SET mps_id=2 WHERE id=200"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE mps_fabricacion_detalle SET lote_ordinal=0 WHERE id=200"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE mps_fabricacion_detalle SET lote_ordinal=NULL WHERE id=200"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("INSERT INTO orden_fabricacion VALUES (999,12,'PLANIFICADA')"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("DELETE FROM mps_fabricacion_detalle WHERE id=12"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE productos SET tiempo_dias_fabricacion_of=-1 WHERE producto_id='S1'"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE productos SET tiempo_dias_fabricacion_of=0 WHERE producto_id='T1'"));
        jdbc.update("UPDATE productos SET tiempo_dias_fabricacion_of=0 WHERE producto_id='S1'");
        assertEquals(0, jdbc.queryForObject("SELECT tiempo_dias_fabricacion_of FROM productos WHERE producto_id='S1'", Integer.class));
    }

    @Test
    void intercambioLunesMartesSeValidaAlCommitYConservaTarjetasYLotes() throws Exception {
        flyway("2").migrate();
        insertarTarjeta(100, "2026-12-07", "ACTIVO");
        insertarTarjeta(101, "2026-12-08", "ACTIVO");
        insertarLote(200, 100, 7);
        insertarLote(201, 101, 9);
        var identidadesAntes = identidadesLotes();

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            // El primer UPDATE ocupa temporalmente el martes de la segunda tarjeta.
            moverTarjeta(connection, 100, "2026-12-08");
            moverTarjeta(connection, 101, "2026-12-07");
            assertDoesNotThrow(connection::commit);
        }

        assertEquals("2026-12-08", entrega(100));
        assertEquals("2026-12-07", entrega(101));
        assertEquals(identidadesAntes, identidadesLotes(), "Mover no recrea ni renumera los lotes");
        comprobarFechasDeLotes(100, "2026-12-07", "2026-12-08");
        comprobarFechasDeLotes(101, "2026-12-06", "2026-12-07");
    }

    @Test
    void altaPuedeOcuparLaFechaQueOtraTarjetaAbandonaEnLaMismaTransaccion() throws Exception {
        flyway("2").migrate();
        insertarTarjeta(100, "2026-12-07", "ACTIVO");
        insertarLote(200, 100, 7);
        var loteExistente = identidadesLotes();

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            // Orden de escritura adverso: el alta ocurre antes de liberar su clave.
            try (var statement = connection.prepareStatement("""
                    INSERT INTO mps_fabricacion_item(id,mps_id,semiterminado_id,semiterminado_nombre,
                        unidad_medida,fecha_entrega,lote_size_aplicado,tiempo_dias_fabricacion_aplicado,
                        numero_lotes,cantidad_total,posicion)
                    VALUES (101,1,'S1','Nueva base','KG',DATE '2026-12-07',2.5000,1,1,2.5000,1)
                    """)) {
                assertEquals(1, statement.executeUpdate());
            }
            moverTarjeta(connection, 100, "2026-12-08");
            try (var statement = connection.prepareStatement("""
                    INSERT INTO mps_fabricacion_detalle(id,mps_id,semiterminado_id,cantidad,unidad_medida,
                        fecha_inicio,fecha_final,posicion,item_id,lote_ordinal)
                    VALUES (201,1,'S1',2.5000,'KG',TIMESTAMP '2026-12-06 00:00:00',
                        TIMESTAMP '2026-12-07 00:00:00',1,101,1)
                    """)) {
                assertEquals(1, statement.executeUpdate());
            }
            assertDoesNotThrow(connection::commit);
        }

        assertEquals("2026-12-08", entrega(100));
        assertEquals("2026-12-07", entrega(101));
        assertEquals(loteExistente.getFirst(), identidadesLotes().getFirst());
        assertEquals(7, jdbc.queryForObject("SELECT lote_ordinal FROM mps_fabricacion_detalle WHERE id=200", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT lote_ordinal FROM mps_fabricacion_detalle WHERE id=201", Integer.class));
        assertEquals(101L, jdbc.queryForObject("SELECT item_id FROM mps_fabricacion_detalle WHERE id=201", Long.class));
        comprobarFechasDeLotes(100, "2026-12-07", "2026-12-08");
        comprobarFechasDeLotes(101, "2026-12-06", "2026-12-07");
    }

    @Test
    void duplicadoFinalSeRechazaAlCommitYRevierteElMovimiento() throws Exception {
        flyway("2").migrate();
        insertarTarjeta(100, "2026-12-07", "ACTIVO");
        insertarTarjeta(101, "2026-12-08", "ACTIVO");
        insertarLote(200, 100, 7);
        var identidadesAntes = identidadesLotes();

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            // Ejecutar el UPDATE es válido; el resultado global duplicado no lo es.
            assertDoesNotThrow(() -> moverTarjeta(connection, 100, "2026-12-08"));
            SQLException error = assertThrows(SQLException.class, connection::commit);
            assertEquals("23505", error.getSQLState());
            assertTrue(error.getMessage().contains("uk_mps_of_item_activo"));
            connection.rollback();
        }

        assertEquals("2026-12-07", entrega(100));
        assertEquals("2026-12-08", entrega(101));
        assertEquals(identidadesAntes, identidadesLotes());
        comprobarFechasDeLotes(100, "2026-12-06", "2026-12-07");
    }

    @Test
    void canceladasPuedenRepetirFechaSinPermitirDosActivasEnAutocommit() {
        flyway("2").migrate();
        insertarTarjeta(100, "2026-12-07", "ACTIVO");
        insertarTarjeta(101, "2026-12-07", "CANCELADO");
        insertarTarjeta(102, "2026-12-07", "CANCELADO");

        assertEquals(3, contar("mps_fabricacion_item", "fecha_entrega=DATE '2026-12-07'"));
        assertTrue(jdbc.queryForObject("SELECT clave_activa FROM mps_fabricacion_item WHERE id=100", Boolean.class));
        assertNull(jdbc.queryForObject("SELECT clave_activa FROM mps_fabricacion_item WHERE id=101", Boolean.class));
        assertNull(jdbc.queryForObject("SELECT clave_activa FROM mps_fabricacion_item WHERE id=102", Boolean.class));
        // JdbcTemplate sin transacción confirma cada sentencia: el error surge al
        // terminar este UPDATE, aunque la restricción sea inicialmente diferida.
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE mps_fabricacion_item SET estado='ACTIVO' WHERE id=101"));
        assertEquals("CANCELADO", jdbc.queryForObject("SELECT estado FROM mps_fabricacion_item WHERE id=101", String.class));
        assertEquals(1, contar("mps_fabricacion_item", "estado='ACTIVO'"));
    }

    private void insertarTarjeta(long id, String fecha, String estado) {
        jdbc.update("""
                INSERT INTO mps_fabricacion_item(id,mps_id,semiterminado_id,semiterminado_nombre,
                    unidad_medida,fecha_entrega,lote_size_aplicado,tiempo_dias_fabricacion_aplicado,
                    numero_lotes,cantidad_total,posicion,estado)
                VALUES (?,1,'S1','Base','KG',?,2.5000,1,1,2.5000,0,?)
                """, id, Date.valueOf(fecha), estado);
    }

    private void insertarLote(long id, long itemId, int ordinal) {
        jdbc.update("""
                INSERT INTO mps_fabricacion_detalle(id,mps_id,semiterminado_id,cantidad,unidad_medida,
                    fecha_inicio,fecha_final,posicion,item_id,lote_ordinal)
                SELECT ?,mps_id,semiterminado_id,lote_size_aplicado,unidad_medida,
                    fecha_entrega - INTERVAL '1 day',fecha_entrega,0,id,?
                FROM mps_fabricacion_item WHERE id=?
                """, id, ordinal, itemId);
    }

    private void moverTarjeta(Connection connection, long id, String entrega) throws SQLException {
        try (var statement = connection.prepareStatement("UPDATE mps_fabricacion_item SET fecha_entrega=? WHERE id=?")) {
            statement.setDate(1, Date.valueOf(entrega)); statement.setLong(2, id);
            assertEquals(1, statement.executeUpdate());
        }
        try (var statement = connection.prepareStatement("""
                UPDATE mps_fabricacion_detalle d SET
                    fecha_inicio=i.fecha_entrega - INTERVAL '1 day',fecha_final=i.fecha_entrega
                FROM mps_fabricacion_item i WHERE d.item_id=i.id AND i.id=?
                """)) {
            statement.setLong(1, id); statement.executeUpdate();
        }
    }

    private String entrega(long id) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "SELECT fecha_entrega FROM mps_fabricacion_item WHERE id=?", Date.class, id)).toString();
    }

    private List<Map<String, Object>> identidadesLotes() {
        return jdbc.queryForList("""
                SELECT id,item_id,lote_ordinal,semiterminado_id,cantidad,unidad_medida
                FROM mps_fabricacion_detalle WHERE item_id IS NOT NULL ORDER BY id
                """);
    }

    private void comprobarFechasDeLotes(long itemId, String inicio, String fin) {
        assertEquals(inicio + " 00:00:00", jdbc.queryForObject(
                "SELECT to_char(fecha_inicio,'YYYY-MM-DD HH24:MI:SS') FROM mps_fabricacion_detalle WHERE item_id=?", String.class, itemId));
        assertEquals(fin + " 00:00:00", jdbc.queryForObject(
                "SELECT to_char(fecha_final,'YYYY-MM-DD HH24:MI:SS') FROM mps_fabricacion_detalle WHERE item_id=?", String.class, itemId));
    }

    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(dataSource)
                .locations("filesystem:" + migrations.toAbsolutePath().toString().replace('\\', '/'))
                .baselineOnMigrate(false).cleanDisabled(true).validateOnMigrate(true)
                .validateMigrationNaming(true).target(target).load();
    }
    private String modelo(int id) {
        return jdbc.queryForObject("SELECT modelo_programacion FROM mps_fabricacion_semanal WHERE id=?", String.class, id);
    }
    private int contar(String tabla, String predicado) {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT count(*) FROM " + tabla + " WHERE " + predicado, Integer.class));
    }
}
