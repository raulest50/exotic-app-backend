package exotic.app.planta.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Public identity of the backend artifact; unavailable metadata remains null. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ApplicationVersionResponse(
        String component,
        String origin,
        String revision,
        String commitMessage,
        String committedAt,
        String builtAt,
        Boolean dirty,
        String ciRunNumber,
        String ciRunId,
        String ciRunAttempt,
        String buildRunId,
        String buildRunAttempt
) {
}
