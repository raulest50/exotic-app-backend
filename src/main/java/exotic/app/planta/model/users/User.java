package exotic.app.planta.model.users;

import com.fasterxml.jackson.annotation.JsonManagedReference;
import com.fasterxml.jackson.annotation.JsonIgnore;
import exotic.app.planta.model.commons.TipoIdentificacion;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

@Entity
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Table(name = "users", uniqueConstraints = @UniqueConstraint(
        name = "uq_users_documento", columnNames = {"tipo_identificacion", "numero_identificacion"}))
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_identificacion", length = 20)
    private TipoIdentificacion tipoIdentificacion;

    @Column(name = "numero_identificacion", length = 30)
    private String numeroIdentificacion;

    /** Current document for new evidence; historical snapshots retain their original text. */
    @Transient @JsonIgnore
    public String getDocumentoIdentificacion() {
        return tipoIdentificacion == null || numeroIdentificacion == null || numeroIdentificacion.isBlank()
                ? null : tipoIdentificacion.name() + " " + numeroIdentificacion;
    }

    @Column(unique = true) // username must be unique
    private String username;

    private String nombreCompleto;

    private String password;  // always stored as encoded (hashed) password

    private String email;

    // opcional
    private String cel;

    //opcional
    private String direccion;

    //opcional
    private LocalDate fechaNacimiento;

    /**
     * 1: activo
     * 2: inactivo
     */
    private int estado;

    @OneToMany(mappedBy = "user", fetch = FetchType.EAGER, cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    @JsonManagedReference("userModuloAccesos")
    private Set<ModuloAcceso> moduloAccesos = new HashSet<>();

}
