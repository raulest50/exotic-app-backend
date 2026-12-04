package exotic.app.planta.model.organizacion.personal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** Configuracion unica; el aviso aceptado se conserva por separado en cada visita. */
@Entity
@Table(name = "visitantes_configuracion")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VisitantesConfiguracion {
    @Id
    private Long id;

    @Version
    @Column(nullable = false)
    private Long version;

    @Column(nullable = false)
    private boolean habilitado;

    @Column(nullable = false, length = 160)
    private String responsable;

    @Column(nullable = false, length = 200)
    private String contacto;

    @Column(nullable = false, length = 60)
    private String telefono;

    @Column(name = "politica_texto", nullable = false, columnDefinition = "TEXT")
    private String politicaTexto;

    @Column(name = "actualizado_en", columnDefinition = "TIMESTAMP WITH TIME ZONE")
    private Instant actualizadoEn;

    @Column(name = "actualizado_por", length = 255)
    private String actualizadoPor;

    public void actualizar(boolean habilitado, String responsable, String contacto, String telefono,
                           String politicaTexto, Instant actualizadoEn, String actualizadoPor) {
        this.habilitado = habilitado;
        this.responsable = responsable;
        this.contacto = contacto;
        this.telefono = telefono;
        this.politicaTexto = politicaTexto;
        this.actualizadoEn = actualizadoEn;
        this.actualizadoPor = actualizadoPor;
    }
}
