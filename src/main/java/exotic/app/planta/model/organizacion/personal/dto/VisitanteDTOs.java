package exotic.app.planta.model.organizacion.personal.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import exotic.app.planta.model.organizacion.personal.RegistroVisitante.Genero;
import exotic.app.planta.model.organizacion.personal.RegistroVisitante.Estado;
import exotic.app.planta.model.organizacion.personal.RegistroVisitante.Motivo;
import exotic.app.planta.model.organizacion.personal.RegistroVisitante.TipoIngreso;

import java.time.Instant;
import java.util.Set;

public final class VisitanteDTOs {
    private VisitanteDTOs() {
    }

    public record CrearRequest(String cedula, String nombreCompleto, Integer edad, Genero genero,
                               Motivo motivo, String motivoOtro, String cargoEmpresa, TipoIngreso tipoIngreso,
                               String areaPersonaVisita, Boolean aceptaDatosPersonales, String consentimientoVersion,
                               Boolean autorizaFirma, String firmaBase64) {
        /** Evita convertir numeros, decimales o ordinales en datos personales validos. */
        @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
        public static CrearRequest fromJson(
                @JsonProperty("cedula") JsonNode cedula,
                @JsonProperty("nombreCompleto") JsonNode nombreCompleto,
                @JsonProperty("edad") JsonNode edad,
                @JsonProperty("genero") JsonNode genero,
                @JsonProperty("motivo") JsonNode motivo,
                @JsonProperty("motivoOtro") JsonNode motivoOtro,
                @JsonProperty("cargoEmpresa") JsonNode cargoEmpresa,
                @JsonProperty("tipoIngreso") JsonNode tipoIngreso,
                @JsonProperty("areaPersonaVisita") JsonNode areaPersonaVisita,
                @JsonProperty("aceptaDatosPersonales") JsonNode aceptaDatosPersonales,
                @JsonProperty("consentimientoVersion") JsonNode consentimientoVersion,
                @JsonProperty("autorizaFirma") JsonNode autorizaFirma,
                @JsonProperty("firmaBase64") JsonNode firmaBase64) {
            return new CrearRequest(texto(cedula), texto(nombreCompleto), entero(edad), leerGenero(genero),
                    leerMotivo(motivo), texto(motivoOtro), texto(cargoEmpresa), leerTipoIngreso(tipoIngreso),
                    texto(areaPersonaVisita), booleano(aceptaDatosPersonales), texto(consentimientoVersion),
                    booleano(autorizaFirma), texto(firmaBase64));
        }
    }

    public record Confirmacion(Instant fechaRegistro) {
    }

    public record Configuracion(long version, boolean habilitado, String responsable, String contacto,
                                String telefono, String politicaTexto, Instant actualizadoEn, String actualizadoPor) { }

    public record GuardarConfiguracionRequest(long version, boolean habilitado, String responsable,
                                             String contacto, String telefono, String politicaTexto) {
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        public static GuardarConfiguracionRequest fromJson(JsonNode payload) {
            if (payload == null || !payload.isObject() || payload.size() != 6
                    || !payload.has("version") || !payload.get("version").isIntegralNumber()
                    || !payload.get("version").canConvertToLong() || payload.get("version").longValue() < 0
                    || !payload.has("habilitado") || !payload.get("habilitado").isBoolean()
                    || !esTexto(payload, "responsable") || !esTexto(payload, "contacto")
                    || !esTexto(payload, "telefono") || !esTexto(payload, "politicaTexto")) {
                throw new IllegalArgumentException("Configuracion invalida.");
            }
            return new GuardarConfiguracionRequest(payload.get("version").longValue(),
                    payload.get("habilitado").booleanValue(), payload.get("responsable").textValue(),
                    payload.get("contacto").textValue(), payload.get("telefono").textValue(),
                    payload.get("politicaTexto").textValue());
        }

        private static boolean esTexto(JsonNode payload, String nombre) {
            return payload.has(nombre) && payload.get(nombre).isTextual();
        }
    }

    public record AvisoFirmaSalida(String version, String autorizacionFirma) { }

    public record RegistrarSalidaRequest(String fechaSalida, Boolean autorizaFirmaSalida,
                                         String firmaSalidaBase64, String firmaSalidaVersion) {
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        public static RegistrarSalidaRequest fromJson(JsonNode payload) {
            if (payload == null || !payload.isObject()
                    || !payload.has("fechaSalida") || !payload.get("fechaSalida").isTextual()) {
                throw new IllegalArgumentException("La fecha de salida debe ser texto ISO 8601 con offset.");
            }
            Set<String> campos = Set.of("fechaSalida", "autorizaFirmaSalida", "firmaSalidaBase64", "firmaSalidaVersion");
            payload.fieldNames().forEachRemaining(campo -> {
                if (!campos.contains(campo)) throw new IllegalArgumentException("Campo de salida no permitido.");
            });
            return new RegistrarSalidaRequest(payload.get("fechaSalida").textValue(),
                    booleano(payload.get("autorizaFirmaSalida")), texto(payload.get("firmaSalidaBase64")),
                    texto(payload.get("firmaSalidaVersion")));
        }
    }

    public record Registro(Long id, String cedula, String nombreCompleto, Integer edad,
                           Genero genero, Motivo motivo, String motivoOtro, Instant fechaRegistro,
                           String cargoEmpresa, TipoIngreso tipoIngreso, String areaPersonaVisita,
                           boolean firmaRegistrada, Estado estado, Instant fechaSalida,
                           Instant salidaRegistradaEn, Long salidaRegistradaPorId,
                           String salidaRegistradaPorUsername, boolean firmaSalidaRegistrada) { }

    private static Boolean booleano(JsonNode valor) {
        if (valor == null || valor.isNull()) return null;
        if (!valor.isBoolean()) throw new IllegalArgumentException("Tipo de dato invalido.");
        return valor.booleanValue();
    }

    private static TipoIngreso leerTipoIngreso(JsonNode valor) {
        String codigo = texto(valor);
        if (codigo == null) return null;
        for (TipoIngreso tipo : TipoIngreso.values()) if (tipo.name().equals(codigo)) return tipo;
        throw new IllegalArgumentException("Tipo de ingreso invalido.");
    }

    private static String texto(JsonNode valor) {
        if (valor == null || valor.isNull()) return null;
        if (!valor.isTextual()) throw new IllegalArgumentException("Tipo de dato invalido.");
        return valor.textValue();
    }

    private static Integer entero(JsonNode valor) {
        if (valor == null || valor.isNull()) return null;
        if (!valor.isIntegralNumber() || !valor.canConvertToInt()) {
            throw new IllegalArgumentException("Tipo de dato invalido.");
        }
        return valor.intValue();
    }

    private static Genero leerGenero(JsonNode valor) {
        String codigo = texto(valor);
        if (codigo == null) return null;
        if (Genero.MASCULINO.name().equals(codigo)) return Genero.MASCULINO;
        if (Genero.FEMENINO.name().equals(codigo)) return Genero.FEMENINO;
        throw new IllegalArgumentException("Genero invalido.");
    }

    private static Motivo leerMotivo(JsonNode valor) {
        String codigo = texto(valor);
        if (codigo == null) return null;
        for (Motivo motivo : Motivo.values()) {
            if (motivo.name().equals(codigo)) return motivo;
        }
        throw new IllegalArgumentException("Motivo invalido.");
    }
}
