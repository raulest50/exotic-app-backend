package exotic.app.planta.model.produccion.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import exotic.app.planta.model.produccion.despeje.ItemPlantillaDespeje.Tipo;
import exotic.app.planta.model.produccion.despeje.ItemPlantillaDespeje.Valor;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Contrato explícito: las identidades y el contexto se resuelven en el servidor. */
public final class DespejeLineaDTOs {
    private DespejeLineaDTOs() {}
    public record Actor(Long id, String username, String nombre) {}
    public record Familia(Long id, Integer areaId, String nombre, long version) {}
    public record FamiliaRequest(String nombre) {}
    public record Config(Integer areaId, boolean requiereDespeje, boolean requiereRevision,
                         long revisionContexto, boolean antecedenteConocido,
                         Long ultimoLoteId, String ultimoLoteNumero, Long ocupanteSeguimientoId,
                         Long ocupanteOperacionId, long version) {}
    @JsonIgnoreProperties("confirmaLineaExclusiva")
    public record ConfigRequest(Boolean requiereDespeje, Boolean requiereRevision, Long version) {}
    public record ItemRequest(Integer orden, String texto, Tipo tipo, Boolean obligatorio,
                              Boolean permiteNa, Valor respuestaConforme, BigDecimal minimo, BigDecimal maximo) {}
    public record Item(Long id, int orden, String texto, Tipo tipo, boolean obligatorio,
                       boolean permiteNa, Valor respuestaConforme, BigDecimal minimo, BigDecimal maximo) {}
    public record PlantillaRequest(Long id, Long version, String nombre, String motivoCambio,
                                   List<ItemRequest> items, Long familiaId) {}
    public record Plantilla(Long id, Integer areaId, int numero, String nombre, String estado,
                            String motivoCambio, LocalDateTime vigenteDesde, LocalDateTime vigenteHasta,
                            long version, List<Item> items, Long familiaId, String familiaNombre) {}
    public record PrepararRequest(Long seguimientoId, Long operacionId, Boolean nuevoIntento, Long familiaId) {}
    public record Preparacion(boolean requiereDespeje, boolean requiereRevision,
                              boolean puedeIniciar, String motivo, List<Requisito> requisitos, List<String> avisos) {}
    public record Requisito(Long familiaId, String familiaNombre, boolean listo, String motivo, Ejecucion ejecucion) {}
    public record Respuesta(Long itemId, Valor valor, BigDecimal numero, String observacion) {}
    public record GuardarRequest(Long version, Boolean confirmaAntecedenteDesconocido,
                                 String observacionAntecedente, String observaciones,
                                 List<Respuesta> respuestas) {}
    public record EnviarRequest(Long version) {}
    public record RevisarRequest(Long version, Boolean aprobar, String motivo) {}
    public record Ejecucion(Long id, Integer areaId, String areaNombre, Long seguimientoId,
                            Long operacionId, Integer ordenProduccionId, Long ordenFabricacionId,
                            int intento, long revisionContexto, String estado, Plantilla plantilla,
                            boolean requiereRevision, Long loteActualId, String loteActualNumero,
                            String productoActualId, String productoActualNombre,
                            Long loteAnteriorId, String loteAnteriorNumero,
                            String productoAnteriorId, String productoAnteriorNombre, boolean antecedenteConocido,
                            boolean confirmaAntecedenteDesconocido, String observacionAntecedente,
                            String observaciones, String motivoRevision, String motivoInvalidacion,
                            LocalDateTime creadaEn, LocalDateTime enviadaEn, LocalDateTime revisadaEn,
                            LocalDateTime utilizadaEn, Actor creadaPor, Actor enviadaPor, Actor revisadaPor,
                            String contenidoSha256, long version, List<Respuesta> respuestas,
                            Long familiaId, String familiaNombre) {}
}
