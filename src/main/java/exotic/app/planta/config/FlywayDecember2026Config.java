package exotic.app.planta.config;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.CoreMigrationType;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A new migration line with two explicit origins: a fresh SQL root, or the
 * operator-attested adoption of staging V137. Never repairs an old history.
 */
@Configuration(proxyBeanMethods = false)
@Profile("schema-v1-202612")
public class FlywayDecember2026Config {

    private static final String LINE = "schema-v1-202612";
    private static final String DIRECTORY = "db/migration-v1-202612/";
    private static final String ROOT_SCRIPT = "V001__esquema_actual_consolidado_202612.sql";
    private static final String ARCHIVE_SCHEMA = "flyway_archive_v137";
    private static final String ARCHIVE_HISTORY = ARCHIVE_SCHEMA + ".flyway_schema_history";
    private static final String ADOPTION_MARKER = ARCHIVE_SCHEMA + ".schema_line_adoption";
    private static final String BASELINE_SCRIPT = "<< Flyway Baseline >>";
    private static final String ADOPTION_FLAG = "exotic.schema-202612.staging-adoption-enabled";
    private static final String STAGING_DATABASE = "exotic_staging";
    private static final MigrationVersion ROOT_VERSION = MigrationVersion.fromVersion("1");
    private static final MigrationVersion SOURCE_VERSION = MigrationVersion.fromVersion("137");
    private static final Pattern SCRIPT = Pattern.compile("V([0-9]+)__[A-Za-z0-9][A-Za-z0-9_-]*\\.sql");
    private static final Set<String> LINEAGE_KEYS = Set.of("schemaVersion", "line", "rootScript",
            "rootSha256", "sourceVersion", "sourceHistorySha256", "sourceSchemaSha256", "adoptionDatabase");

    public FlywayDecember2026Config(Environment environment) {
        // This configuration is created even when Flyway auto-configuration is disabled.
        // Checking only inside the migration strategy would never run in that case.
        requireExclusiveProfile(environment);
        if (!environment.getProperty("spring.flyway.enabled", Boolean.class, false)
                || !"validate".equals(environment.getProperty("spring.jpa.hibernate.ddl-auto"))) {
            throw rejected("El perfil exige Flyway habilitado e Hibernate ddl-auto=validate.");
        }
        String hibernateOverride = environment.getProperty("spring.jpa.properties.hibernate.hbm2ddl.auto");
        if (hibernateOverride != null && !"validate".equals(hibernateOverride)) {
            throw rejected("Un override Hibernate no puede sustituir la validacion del esquema.");
        }
    }

    @Bean
    FlywayConfigurationCustomizer december2026FlywayValidation(Environment environment) {
        requireExclusiveProfile(environment);
        return configuration -> configuration.ignoreMigrationPatterns(new String[0]);
    }

    @Bean
    FlywayMigrationStrategy december2026FlywayMigrationStrategy(Environment environment) {
        requireExclusiveProfile(environment);
        return flyway -> migrate(flyway, environment);
    }

    private static void migrate(Flyway flyway, Environment environment) {
        requireSettings(flyway);
        Lineage lineage = readLineage(flyway.getConfiguration().getClassLoader());
        boolean publicHistory;
        boolean adopted;
        try (Connection connection = flyway.getConfiguration().getDataSource().getConnection()) {
            publicHistory = relationExists(connection, "public.flyway_schema_history");
            adopted = archiveSchemaExists(connection);
            if (adopted) {
                verifyAdoption(connection, lineage);
            } else if (!publicHistory) {
                requireEmptyPublicSchema(connection);
            }
        } catch (SQLException exception) {
            throw rejected("No fue posible comprobar la procedencia de la base.", exception);
        }

        if (!publicHistory && adopted) {
            if (!environment.getProperty(ADOPTION_FLAG, Boolean.class, false)
                    || environment.acceptsProfiles(Profiles.of("prod", "production"))) {
                throw rejected("La adopcion pendiente requiere autorizacion temporal exclusiva de staging.");
            }
            // Explicit operator adoption only. baseline-on-migrate remains disabled.
            flyway.baseline();
        }

        verifyCurrentHistory(flyway, adopted, !publicHistory && !adopted);
        flyway.migrate();
        // Recheck the new root/baseline after a fresh installation or a pending adoption.
        verifyCurrentHistory(flyway, adopted, false);
    }

    private static void requireExclusiveProfile(Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("schema-v1"))) {
            throw rejected("Los perfiles schema-v1 y schema-v1-202612 son excluyentes.");
        }
    }

    private static void requireSettings(Flyway flyway) {
        var configuration = flyway.getConfiguration();
        var locations = configuration.getLocations();
        if (locations.length != 1 || !("classpath:" + DIRECTORY.substring(0, DIRECTORY.length() - 1))
                .equals(locations[0].getDescriptor())
                || configuration.isBaselineOnMigrate() || !configuration.isCleanDisabled()
                || !configuration.isValidateOnMigrate() || configuration.isOutOfOrder()
                || configuration.isSkipExecutingMigrations() || configuration.isPlaceholderReplacement()
                || configuration.isSkipDefaultResolvers()
                || !"V".equals(configuration.getSqlMigrationPrefix())
                || !"__".equals(configuration.getSqlMigrationSeparator())
                || configuration.getSqlMigrationSuffixes().length != 1
                || !".sql".equals(configuration.getSqlMigrationSuffixes()[0])
                || !MigrationVersion.LATEST.equals(configuration.getTarget())
                || !ROOT_VERSION.equals(configuration.getBaselineVersion())
                || !BASELINE_SCRIPT.equals(configuration.getBaselineDescription())
                || !"flyway_schema_history".equals(configuration.getTable())
                || !"public".equals(configuration.getDefaultSchema())
                || configuration.getSchemas().length != 1 || !"public".equals(configuration.getSchemas()[0])
                || configuration.getIgnoreMigrationPatterns().length != 0) {
            throw rejected("La configuracion Flyway no corresponde a la linea consolidada estricta.");
        }
    }

    private static Lineage readLineage(ClassLoader loader) {
        try (InputStream stream = loader.getResourceAsStream(DIRECTORY + "lineage.json")) {
            if (stream == null) throw rejected("Falta el manifiesto runtime de procedencia.");
            byte[] bytes = stream.readNBytes(65_537);
            if (bytes.length > 65_536) throw rejected("El manifiesto runtime excede el tamano permitido.");
            ObjectMapper mapper = new ObjectMapper()
                    .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
            JsonNode json = mapper.readTree(bytes);
            Set<String> keys = new HashSet<>();
            if (json == null || !json.isObject()) throw rejected("Manifiesto runtime no valido.");
            json.fieldNames().forEachRemaining(keys::add);
            if (!keys.equals(LINEAGE_KEYS) || !json.path("schemaVersion").isIntegralNumber()
                    || json.path("schemaVersion").intValue() != 1
                    || !LINE.equals(text(json, "line")) || !ROOT_SCRIPT.equals(text(json, "rootScript"))
                    || !"137".equals(text(json, "sourceVersion"))
                    || !STAGING_DATABASE.equals(text(json, "adoptionDatabase"))) {
                throw rejected("El manifiesto runtime pertenece a otra linea o corte.");
            }
            Lineage lineage = new Lineage(hash(json, "rootSha256"), hash(json, "sourceHistorySha256"),
                    hash(json, "sourceSchemaSha256"));
            try (InputStream sql = loader.getResourceAsStream(DIRECTORY + ROOT_SCRIPT)) {
                if (sql == null) throw rejected("Falta la raiz SQL consolidada.");
                String normalized = new String(sql.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
                if (normalized.indexOf('\r') >= 0 || !lineage.rootSha256().equals(sha256(normalized))) {
                    throw rejected("La raiz SQL no coincide con su procedencia verificada.");
                }
            }
            return lineage;
        } catch (IOException exception) {
            throw rejected("No fue posible leer la procedencia del artefacto.", exception);
        }
    }

    private static String text(JsonNode json, String key) {
        JsonNode value = json.get(key);
        if (value == null || !value.isTextual()) throw rejected("Campo runtime no valido: " + key);
        return value.textValue();
    }

    private static String hash(JsonNode json, String key) {
        String value = text(json, key);
        if (!value.matches("[a-f0-9]{64}")) throw rejected("Huella runtime no valida: " + key);
        return value;
    }

    private static void verifyAdoption(Connection connection, Lineage lineage) throws SQLException {
        if (!relationExists(connection, ARCHIVE_HISTORY) || !relationExists(connection, ADOPTION_MARKER)) {
            throw rejected("El archivo de procedencia esta incompleto.");
        }
        String sql = "SELECT line_id, environment, database_name, source_version, source_history_sha256, "
                + "source_schema_sha256, root_sha256, prepared_at, prepared_by, current_database() AS actual_database "
                + "FROM " + ADOPTION_MARKER;
        try (var statement = connection.createStatement(); ResultSet row = statement.executeQuery(sql)) {
            if (!row.next() || !LINE.equals(row.getString("line_id"))
                    || !"staging".equals(row.getString("environment"))
                    || !STAGING_DATABASE.equals(row.getString("database_name"))
                    || !STAGING_DATABASE.equals(row.getString("actual_database"))
                    || !"137".equals(row.getString("source_version"))
                    || !lineage.sourceHistorySha256().equals(row.getString("source_history_sha256"))
                    || !lineage.sourceSchemaSha256().equals(row.getString("source_schema_sha256"))
                    || !lineage.rootSha256().equals(row.getString("root_sha256"))
                    || row.getTimestamp("prepared_at") == null || row.getString("prepared_by") == null
                    || row.getString("prepared_by").isBlank() || row.next()) {
                throw rejected("El marcador de adopcion no corresponde al staging y artefacto reconocidos.");
            }
        }
        if (!lineage.sourceHistorySha256().equals(archivedHistoryHash(connection))) {
            throw rejected("El historial archivado difiere del historial V137 autorizado.");
        }
    }

    /** Matches the deployment six-field TSV, including signed checksums and a final LF. */
    private static String archivedHistoryHash(Connection connection) throws SQLException {
        String sql = "SELECT installed_rank, version, type, script, checksum, success FROM "
                + ARCHIVE_HISTORY + " ORDER BY installed_rank";
        StringBuilder canonical = new StringBuilder();
        int count = 0;
        int previousRank = 0;
        MigrationVersion previousVersion = null;
        try (var statement = connection.createStatement(); ResultSet row = statement.executeQuery(sql)) {
            while (row.next()) {
                int rank = row.getInt("installed_rank");
                String version = row.getString("version");
                String type = row.getString("type");
                String script = row.getString("script");
                Integer checksum = row.getObject("checksum", Integer.class);
                if (++count > 10_000 || rank <= previousRank || !row.getBoolean("success")
                        || row.wasNull() || version == null || !version.matches("[0-9]{1,20}")) {
                    throw rejected("El historial archivado contiene filas fallidas o no reconocidas.");
                }
                MigrationVersion parsed = MigrationVersion.fromVersion(version);
                if (previousVersion != null && parsed.compareTo(previousVersion) <= 0) {
                    throw rejected("El historial archivado no tiene un orden de versiones estricto.");
                }
                if ("BASELINE".equals(type)) {
                    if (count != 1 || checksum != null || !BASELINE_SCRIPT.equals(script)) {
                        throw rejected("Marcador historico no reconocido en el archivo.");
                    }
                } else {
                    Matcher matcher = SCRIPT.matcher(script == null ? "" : script);
                    if (!"SQL".equals(type) || checksum == null || !matcher.matches()
                            || parsed.compareTo(MigrationVersion.fromVersion(matcher.group(1))) != 0) {
                        throw rejected("Migracion historica no reconocida en el archivo.");
                    }
                }
                canonical.append(rank).append('\t').append(version).append('\t').append(type).append('\t')
                        .append(script).append('\t').append(checksum == null ? "" : checksum)
                        .append("\ttrue\n");
                previousRank = rank;
                previousVersion = parsed;
            }
        }
        if (previousVersion == null || previousVersion.compareTo(SOURCE_VERSION) != 0) {
            throw rejected("El archivo no termina exactamente en la version historica 137.");
        }
        return sha256(canonical.toString());
    }

    private static void verifyCurrentHistory(Flyway flyway, boolean adopted, boolean allowEmpty) {
        MigrationInfo[] rows = flyway.info().applied();
        if (rows.length == 0) {
            // Only an originally absent history in an already checked empty public
            // schema is allowed before migrate(). Afterwards a root is mandatory.
            if (!allowEmpty) throw rejected("El historial publico no contiene la raiz consolidada obligatoria.");
            return;
        }
        int roots = 0;
        int previousRank = 0;
        MigrationVersion previousVersion = null;
        for (MigrationInfo row : rows) {
            MigrationVersion version = row.getVersion();
            Integer rank = row.getInstalledRank();
            if (version == null || rank == null || rank <= previousRank
                    || (previousVersion != null && version.compareTo(previousVersion) <= 0)) {
                throw rejected("El historial publico no pertenece a una linea consolidada ordenada.");
            }
            if (version.compareTo(ROOT_VERSION) == 0) {
                roots++;
                boolean expected = adopted
                        ? CoreMigrationType.BASELINE.equals(row.getType()) && row.getChecksum() == null
                                && BASELINE_SCRIPT.equals(row.getScript())
                        : CoreMigrationType.SQL.equals(row.getType()) && ROOT_SCRIPT.equals(row.getScript());
                if (!expected || rank != 1) throw rejected("La raiz del historial publico no es la reconocida.");
            } else if (version.compareTo(ROOT_VERSION) < 0 || !CoreMigrationType.SQL.equals(row.getType())) {
                throw rejected("El historial publico mezcla otra procedencia o tipo de migracion.");
            }
            previousRank = rank;
            previousVersion = version;
        }
        if (roots != 1) throw rejected("Falta la unica raiz reconocida de la linea consolidada.");
    }

    private static boolean relationExists(Connection connection, String relation) throws SQLException {
        try (var statement = connection.prepareStatement(
                "SELECT EXISTS (SELECT 1 FROM pg_class WHERE oid = to_regclass(?) AND relkind = 'r')")) {
            statement.setString(1, relation);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getBoolean(1);
            }
        }
    }

    private static boolean archiveSchemaExists(Connection connection) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT EXISTS (SELECT 1 FROM pg_namespace WHERE nspname = ?)")) {
            statement.setString(1, ARCHIVE_SCHEMA);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getBoolean(1);
            }
        }
    }

    private static void requireEmptyPublicSchema(Connection connection) throws SQLException {
        String sql = "SELECT EXISTS (SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = 'public') OR EXISTS (SELECT 1 FROM pg_proc p "
                + "JOIN pg_namespace n ON n.oid = p.pronamespace WHERE n.nspname = 'public') "
                + "OR EXISTS (SELECT 1 FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace "
                + "WHERE n.nspname = 'public' AND t.typtype IN ('e', 'd', 'c', 'r', 'm'))";
        try (var statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            result.next();
            if (result.getBoolean(1)) {
                throw rejected("Una base con objetos existentes requiere procedencia reconocida; no se baselinara automaticamente.");
            }
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 no esta disponible.", exception);
        }
    }

    private static IllegalStateException rejected(String message) {
        return new IllegalStateException(LINE + ": " + message);
    }

    private static IllegalStateException rejected(String message, Exception cause) {
        return new IllegalStateException(LINE + ": " + message, cause);
    }

    private record Lineage(String rootSha256, String sourceHistorySha256, String sourceSchemaSha256) { }
}
