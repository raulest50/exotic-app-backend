package exotic.app.planta.model.produccion.fabricacion;

import exotic.app.planta.model.producto.SemiTerminado;
import exotic.app.planta.model.produccion.EstadoMpsSemanalItem;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Tarjeta de planificación; sus detalles conservan la identidad de cada tanda y OF. */
@Entity
@Table(name = "mps_fabricacion_item")
@Getter
@Setter
public class MpsFabricacionItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "mps_id", nullable = false)
    private MpsFabricacionSemanal mps;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "semiterminado_id", nullable = false)
    private SemiTerminado semiTerminado;
    @Column(name = "semiterminado_nombre", nullable = false, length = 200)
    private String semiTerminadoNombre;
    @Column(name = "unidad_medida", nullable = false, length = 20)
    private String unidadMedida;
    @Column(name = "fecha_entrega", nullable = false)
    private LocalDate fechaEntrega;
    @Column(name = "lote_size_aplicado", nullable = false, precision = 18, scale = 4)
    private BigDecimal loteSizeAplicado;
    @Column(name = "tiempo_dias_fabricacion_aplicado", nullable = false)
    private int tiempoDiasFabricacionAplicado;
    @Column(name = "numero_lotes", nullable = false)
    private int numeroLotes;
    @Column(name = "cantidad_total", nullable = false, precision = 18, scale = 4)
    private BigDecimal cantidadTotal;
    @Column(length = 2000)
    private String observaciones;
    @Column(nullable = false)
    private int posicion;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private EstadoMpsSemanalItem estado = EstadoMpsSemanalItem.ACTIVO;
    @OneToMany(mappedBy = "item") @OrderBy("loteOrdinal ASC")
    private List<MpsFabricacionDetalle> lotes = new ArrayList<>();
}
