package exotic.app.planta.model.produccion.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import exotic.app.planta.model.produccion.EstadoMpsSemanal;
import exotic.app.planta.model.produccion.EstadoMpsSemanalItem;
import exotic.app.planta.model.produccion.fabricacion.ModeloMpsFabricacion;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public final class MpsFabricacionProgramacionDTOs {
    private MpsFabricacionProgramacionDTOs() {}
    @Data
    public static class GuardarProgramacionRequest {
        @PositiveOrZero private Long version;
        @NotNull @Valid @Size(max=1000)
        private List<@NotNull @Valid ItemRequest> items;
    }
    @Data
    public static class ItemRequest {
        @Positive private Long id;
        @NotBlank private String semiTerminadoId;
        @NotNull private LocalDate fechaEntrega;
        @NotNull @Min(1) @Max(1000) @JsonDeserialize(using=EnteroEstrictoDeserializer.class)
        private Integer numeroLotes;
        @Size(max=2000) private String observaciones;
        private BigDecimal loteSizeEsperado;
        @JsonDeserialize(using=EnteroEstrictoDeserializer.class)
        private Integer tiempoDiasFabricacionEsperado;
        private String unidadMedidaEsperada;
    }
    @Data
    public static class ItemResponse {
        private Long id;
        private String semiTerminadoId;
        private String semiTerminadoNombre;
        private String unidadMedida;
        @JsonFormat(shape=JsonFormat.Shape.STRING) private BigDecimal loteSizeAplicado;
        private int tiempoDiasFabricacionAplicado;
        private int numeroLotes;
        @JsonFormat(shape=JsonFormat.Shape.STRING) private BigDecimal cantidadTotal;
        private LocalDate fechaEntrega;
        private LocalDateTime fechaInicio;
        private LocalDateTime fechaFinal;
        private String observaciones;
        private EstadoMpsSemanalItem estado;
        private boolean editable;
        private boolean cancelable;
        private boolean puedeMover;
        private boolean puedeEditarObservaciones;
        private int minimoLotes;
        private String motivoBloqueo;
        private List<LoteResponse> lotes=new ArrayList<>();
    }
    @Data
    public static class LoteResponse {
        private Long id;
        private Integer loteOrdinal;
        @JsonFormat(shape=JsonFormat.Shape.STRING) private BigDecimal cantidad;
        private EstadoMpsSemanalItem estado;
        private Long ordenFabricacionId;
        private String lote;
        private String estadoOrdenFabricacion;
        private boolean loteProvisional;
        private boolean cancelable;
        private String motivoBloqueo;
    }
    @Data
    public static class SemanaResponse {
        private String codigo;
        private int anioSemana;
        private int numeroSemana;
        private LocalDate startDate;
        private LocalDate endDate;
        private Long mpsId;
        private EstadoMpsSemanal estado;
        private ModeloMpsFabricacion modeloProgramacion=ModeloMpsFabricacion.LOTES_ENTREGA;
        private LocalDateTime fechaGeneracionOfs;
    }
    @Data
    public static class SemiterminadoOption {
        private String productoId;
        private String nombre;
        private String unidadMedida;
        @JsonFormat(shape=JsonFormat.Shape.STRING) private BigDecimal loteSize;
        private Integer tiempoDiasFabricacion;
        private String prefijoLote;
        private boolean seleccionable;
        private String motivoBloqueo;
    }
    public static final class EnteroEstrictoDeserializer extends StdDeserializer<Integer> {
        public EnteroEstrictoDeserializer() { super(Integer.class); }
        @Override public Integer deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) return (Integer)context.handleUnexpectedToken(Integer.class,parser);
            return parser.getIntValue();
        }
    }
}
