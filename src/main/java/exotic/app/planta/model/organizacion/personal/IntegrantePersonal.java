package exotic.app.planta.model.organizacion.personal;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import exotic.app.planta.model.users.User;
import exotic.app.planta.model.organigrama.Cargo;
import exotic.app.planta.model.commons.TipoIdentificacion;
import org.hibernate.annotations.DynamicUpdate;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "integrante_personal", uniqueConstraints = @UniqueConstraint(
        name = "uq_integrante_personal_documento", columnNames = {"tipo_identificacion", "numero_identificacion"}))
public class IntegrantePersonal {

    /** Clave interna estable; el documento de identidad puede corregirse sin cambiar las referencias. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(nullable = false)
    private long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_identificacion", nullable = false, length = 20)
    private TipoIdentificacion tipoIdentificacion;

    @Column(name = "numero_identificacion", nullable = false, length = 30)
    private String numeroIdentificacion;

    @Column(nullable = false)
    private String nombres;

    @Column(nullable = false)
    private String apellidos;

    @Column(nullable = false)
    private String celular;

    @Column(nullable = false)
    private String direccion;

    private String email;

    private String nombreContactoEmergencia;

    private String celularContactoEmergencia;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private EstadoCivil estadoCivil;

    private Integer numeroHijos;

    private LocalDate fechaIngreso;

    private String numeroCuentaBancaria;

    private String banco;

    private String cargo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cargo_organigrama_id")
    @JsonIgnore
    private Cargo cargoOrganigrama;

    @Column(name = "version_asignacion_cargo", nullable = false)
    private long versionAsignacionCargo;

    /** El texto libre se conserva solo para trabajadores todavía no asociados. */
    @Transient
    public String getCargoVigente() {
        return cargoOrganigrama == null ? cargo : cargoOrganigrama.getTituloCargo();
    }

    private Departamento departamento;

    private String centroDeCosto;

    private String centroDeProduccion;

    /**
     * en COP, se usa para el centro de costos
     */
    private int salario;

    private Estado estado;

    // La asociacino con un User es opcional
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "usuario_id")
    private User usuario;

    @OneToMany(cascade = CascadeType.ALL, mappedBy = "idIntegrante", orphanRemoval = true)
    @JsonIgnore
    private List<DocTranDePersonal> documentos = new ArrayList<>();

    public enum Departamento {
        PRODUCCION,
        ADMINISTRATIVO,
    }

    public enum Estado {
        ACTIVO,
        INACTIVO,
    }

    public enum EstadoCivil {
        SOLTERO,
        CASADO,
        UNION_LIBRE,
        SEPARADO,
        DIVORCIADO,
        VIUDO,
    }

}
