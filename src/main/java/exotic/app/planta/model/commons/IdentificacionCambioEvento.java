package exotic.app.planta.model.commons;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** Append-only evidence of an identity correction; document snapshots never follow later edits. */
@Entity
@Table(name = "identidad_cambio_evento")
@Getter @Setter @NoArgsConstructor
public class IdentificacionCambioEvento {
    public enum Origen { USER, PERSONAL }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "usuario_id", updatable = false)
    private Long usuarioId;
    @Column(name = "integrante_id", updatable = false)
    private Long integranteId;
    @Column(name = "actor_id", nullable = false, updatable = false)
    private Long actorId;
    @Column(name = "actor_username", nullable = false, updatable = false, length = 255)
    private String actorUsername;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private Origen origen;
    @Column(name = "creado_en", nullable = false, updatable = false)
    private LocalDateTime creadoEn;
    @Column(name = "valores_anteriores", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String valoresAnteriores;
    @Column(name = "valores_nuevos", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String valoresNuevos;

    @PreUpdate @PreRemove
    private void impedirMutacion() {
        throw new IllegalStateException("El historial de correcciones de identificación es inmutable.");
    }
}
