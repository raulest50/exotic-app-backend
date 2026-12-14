package exotic.app.planta.model.organizacion.personal;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/** Evidencia inmutable; los títulos se conservan aunque después cambie el organigrama. */
@Entity
@Table(name = "asignacion_cargo_evento")
@Getter @Setter @NoArgsConstructor
public class AsignacionCargoEvento {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, updatable = false)
    private Long empleadoId;
    @Column(nullable = false, updatable = false, length = 511)
    private String nombreEmpleado;
    @Column(nullable = false, updatable = false)
    private LocalDateTime fecha;
    @Column(updatable = false, length = 255)
    private String cargoAnteriorId;
    @Column(updatable = false, length = 255)
    private String cargoAnteriorTitulo;
    @Column(updatable = false, length = 255)
    private String cargoDestinoId;
    @Column(updatable = false, length = 255)
    private String cargoDestinoTitulo;
    @Column(nullable = false, updatable = false, length = 1500)
    private String motivo;
    @Column(nullable = false, updatable = false, length = 255)
    private String usuarioResponsable;
    @Column(nullable = false, updatable = false)
    private Long actorId;
    @Column(nullable = false, updatable = false)
    private UUID loteId;
}
