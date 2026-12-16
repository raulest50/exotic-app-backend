package exotic.app.planta.service.commons;

import exotic.app.planta.config.runtime.ApplicationRuntimeEnvironmentResolver;
import exotic.app.planta.dto.ApplicationVersionResponse;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/** Reads an immutable build snapshot once; never inspects a live working tree. */
@Service
public class ApplicationVersionService {

    private final ApplicationVersionResponse version;

    public ApplicationVersionService(ApplicationRuntimeEnvironmentResolver environmentResolver) {
        Properties metadata = loadMetadata();
        String origin = value(metadata, "origin");
        if (!Set.of("github-actions", "development", "manual", "unknown").contains(origin == null ? "" : origin)) {
            origin = "unknown";
        }
        if ("manual".equals(origin) && environmentResolver.isLocal()) {
            origin = "development";
        }
        String sourceRevision = revision(value(metadata, "revision"));
        version = new ApplicationVersionResponse(
                "backend", origin, sourceRevision,
                sourceRevision == null ? null : commitMessage(value(metadata, "commitMessage")),
                timestamp(value(metadata, "committedAt")), timestamp(value(metadata, "builtAt")),
                dirty(value(metadata, "dirty")), number(value(metadata, "ciRunNumber")),
                number(value(metadata, "ciRunId")), number(value(metadata, "ciRunAttempt")),
                number(value(metadata, "buildRunId")), number(value(metadata, "buildRunAttempt"))
        );
    }

    public ApplicationVersionResponse getVersion() {
        return version;
    }

    private static Properties loadMetadata() {
        Properties metadata = new Properties();
        try (var input = new ClassPathResource("META-INF/exotic-version.properties").getInputStream()) {
            metadata.load(input);
        } catch (IOException | IllegalArgumentException | SecurityException ignored) {
            // IDE builds and legacy artifacts may omit this optional resource.
            metadata.clear();
        }
        return metadata;
    }

    private static String value(Properties metadata, String key) {
        String value = metadata.getProperty(key);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String revision(String value) {
        return value != null && value.matches("(?:[a-fA-F0-9]{40}|[a-fA-F0-9]{64})")
                ? value.toLowerCase(Locale.ROOT) : null;
    }

    private static String timestamp(String value) {
        try {
            return value == null ? null : OffsetDateTime.parse(value).toInstant().toString();
        } catch (DateTimeException ignored) {
            return null;
        }
    }

    private static String commitMessage(String value) {
        if (value == null || value.length() > 8192) return null;
        String message = value.replace("\r\n", "\n").replace('\r', '\n').trim();
        boolean invalidControl = message.chars().anyMatch(code ->
                (code < 32 && code != 9 && code != 10) || code == 127);
        return message.isBlank() || invalidControl ? null : message;
    }

    private static Boolean dirty(String value) {
        if ("true".equals(value)) return Boolean.TRUE;
        if ("false".equals(value)) return Boolean.FALSE;
        return null;
    }

    private static String number(String value) {
        return value != null && value.matches("[1-9][0-9]{0,19}") ? value : null;
    }
}
