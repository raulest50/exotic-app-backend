package exotic.app.planta.dto;

import exotic.app.planta.model.organizacion.AlcanceMps;
import exotic.app.planta.model.organizacion.AreaOperativa;
import exotic.app.planta.model.organizacion.VisibilidadMps;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AreaOperativaResponseDTO {
    private Integer areaId;
    private String nombre;
    private String descripcion;
    private VisibilidadMps visibilidadMps;
    private AlcanceMps alcanceMps;
    private AreaOperativa.AlcanceEjecucion alcanceEjecucion;
    private boolean requiereEquipoLoteOf;
    private boolean requiereReporteProduccionEtapa;
    private ResponsableAreaDTO responsableArea;

    @Builder.Default
    private List<CategoriaHabilitadaDTO> categoriasHabilitadas = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ResponsableAreaDTO {
        private Long id;
        private exotic.app.planta.model.commons.TipoIdentificacion tipoIdentificacion;
        private String numeroIdentificacion;
        private String username;
        private String nombreCompleto;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CategoriaHabilitadaDTO {
        private Integer categoriaId;
        private String categoriaNombre;
        private Long unidadMedidaId;
        private BigDecimal factorLote;
    }
}
