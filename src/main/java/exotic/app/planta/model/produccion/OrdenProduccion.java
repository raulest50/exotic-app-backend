package exotic.app.planta.model.produccion;


import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import exotic.app.planta.model.empresa.JornadaLaboralVersion;
import exotic.app.planta.model.producto.Producto;
import exotic.app.planta.model.producto.manufacturing.snapshots.ManufacturingVersions;
import exotic.app.planta.model.produccion.ruprocatdesigner.RutaProcesoCatVersion;
import exotic.app.planta.model.users.User;
import exotic.app.planta.model.ventas.Vendedor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;


@Entity
@Table(name = "ordenes_produccion")
@Getter
@Setter
@NoArgsConstructor
public class OrdenProduccion {

    /**
     * A partir de ahora sera un surrogate key
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "orden_id", unique = true, updatable = false, nullable = false)
    private int ordenId;

    /**
     * se agrega unique para cumplir con pedido del cliente que el numero de lote
     * sirva como id para la orden de produccion.
     * Número de lote asignado a esta orden (redundante con Lote.batchNumber para consultas rápidas).
     */
    @Column(name = "lote_asignado", length = 50, unique = true)
    private String loteAsignado;

    @ManyToOne
    @JoinColumn(name = "producto_id")
    private Producto producto;

    /**
     * Snapshot de manufactura que gobierna esta orden. Es opcional para
     * mantener compatibilidad con órdenes históricas; las órdenes liberadas
     * bajo el flujo de batch record deben fijarlo antes de ejecutarse.
     */
    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "manufacturing_version_id")
    private ManufacturingVersions manufacturingVersion;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "ruta_proceso_cat_version_id")
    private RutaProcesoCatVersion rutaProcesoCatVersion;

    /** BOM operativa y asignacion por etapa inmutables. NULL identifica el flujo historico. */
    @JsonIgnore
    @Column(name = "requerimientos_materiales_json", columnDefinition = "TEXT", updatable = false)
    private String requerimientosMaterialesJson;

    /** Decision operativa por nodo congelada antes del primer persist. NULL mantiene legados. */
    @JsonIgnore
    @Column(name = "configuracion_ruta_op_json", columnDefinition = "TEXT", updatable = false)
    private String configuracionRutaOpJson;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "jornada_laboral_version_id")
    private JornadaLaboralVersion jornadaLaboralVersion;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "mps_id")
    private MasterProductionScheduleSemanal mpsSemanal;

    @JsonIgnore
    @OneToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "mps_lote_planificado_id", unique = true)
    private MpsSemanalLotePlanificado mpsLotePlanificado;

    /**
     * Estados de la orden de producción:
     * 0: ABIERTA - Orden creada, sin dispensaciones
     * 11: PRIMERA_DISPENSACION - Se realizó la primera dispensación de materiales
     * 12: SEGUNDA_DISPENSACION - Se realizó la segunda dispensación de materiales
     * 13: TERCERA_DISPENSACION - Se realizó la tercera dispensación de materiales
     * ... (continuar según necesidad: 14, 15, etc.)
     * 3: FABRICACION_COMPLETADA - Producto fabricado, pendiente de ingreso a almacén
     * 2: TERMINADA - Orden finalizada exitosamente (se devolvió mercancía a almacén)
     * -1: CANCELADA - Orden cancelada
     */
    private int estadoOrden;

    @Enumerated(EnumType.STRING)
    @Column(name = "politica_dispensacion_inicio", nullable = false, length = 30)
    private PoliticaDispensacionInicio politicaDispensacionInicio = PoliticaDispensacionInicio.BLOQUEANTE;

    @Column(name = "fecha_aplicacion_politica_dispensacion")
    private LocalDateTime fechaAplicacionPoliticaDispensacion;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado_dispensacion_materiales", nullable = false, length = 40)
    private EstadoDispensacionMateriales estadoDispensacionMateriales = EstadoDispensacionMateriales.PENDIENTE;

    private String observaciones;

    /**
     * Cantidad total planificada a producir. Puede incluir fracciones y nunca debe ser
     * inferior a una unidad para garantizar lotes viables.
     */
    @Column(name = "cantidad_producir", nullable = false)
    private double cantidadProducir = 1.0; // Valor por defecto: 1.0 (al menos una unidad)

    /**
     * instante en el que se crea la orden de produccion en el sistema.
     * debe ser asignada automaticamente por el backend
     */
    @CreationTimestamp
    private LocalDateTime fechaCreacion;

    /**
     * Instante planificado para autorizar el inicio de la orden. No puede ubicarse en el
     * pasado y facilita la coordinación con ventas para asegurar recursos y prioridades.
     */
    @Column(name = "fecha_lanzamiento")
    private LocalDateTime fechaLanzamiento;

    /**
     * Momento objetivo en el que la orden debería estar finalizada según el plan maestro.
     * Facilita el seguimiento de compromisos con clientes y la detección temprana de desvíos.
     */
    @Column(name = "fecha_final_planificada")
    private LocalDateTime fechaFinalPlanificada;

    /**
     * instante en el que realmente se inicia, o almenos que se reporta
     */
    private LocalDateTime fechaInicio;

    /**
     * instante en el que realmente se termina, o almenos que se reporta
     */
    private LocalDateTime fechaFinal;

    /**
     * Auditoría estructurada de la cancelación. Los textos son snapshots para
     * conservar lo que se mostró al momento de cancelar aunque el perfil del
     * usuario cambie posteriormente.
     */
    @Column(name = "cancelada_en")
    private LocalDateTime canceladaEn;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cancelada_por_id")
    private User canceladaPor;

    @Column(name = "cancelada_por_username", length = 255)
    private String canceladaPorUsername;

    @Column(name = "cancelada_por_nombre_completo", length = 255)
    private String canceladaPorNombreCompleto;

    /**
     * Número de pedido comercial que origina la orden. Permite trazar el vínculo con ventas
     * y responder consultas comerciales sobre la fabricación de cada compromiso.
     */
    @Column(name = "numero_pedido_comercial")
    private String numeroPedidoComercial;

    /**
     * Área operativa encargada de ejecutar la orden. Favorece la coordinación entre equipos
     * cuando existen múltiples células de producción.
     */
    @Column(name = "area_operativa")
    private String areaOperativa;

    /**
     * Departamento operativo responsable de supervisar la orden. Permite asignar
     * responsabilidades y escalar desvíos a la gerencia adecuada.
     */
    @Column(name = "departamento_operativo")
    private String departamentoOperativo;

    @ManyToOne
    @JoinColumn(name = "responsable_id", nullable = true)
    private Vendedor vendedorResponsable;


    public OrdenProduccion(Producto producto, String observaciones, double cantidadProducir) {
        this.producto = producto;
        this.observaciones = observaciones;
        this.estadoOrden = 0;
        setCantidadProducir(cantidadProducir);
    }

    // Mantener constructor anterior para compatibilidad
    public OrdenProduccion(Producto producto, String observaciones) {
        this(producto, observaciones, 1);
    }

    public double getCantidadProducir() {
        return cantidadProducir;
    }

    public void setCantidadProducir(double cantidadProducir) {
        this.cantidadProducir = cantidadProducir >= 1.0 ? cantidadProducir : 1.0;
    }

}
