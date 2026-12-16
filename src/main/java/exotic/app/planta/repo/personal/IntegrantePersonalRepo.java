package exotic.app.planta.repo.personal;

import exotic.app.planta.model.organizacion.personal.IntegrantePersonal;
import exotic.app.planta.model.commons.TipoIdentificacion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;

/**
 * Repository for IntegrantePersonal entity
 */
public interface IntegrantePersonalRepo extends JpaRepository<IntegrantePersonal, Long>, JpaSpecificationExecutor<IntegrantePersonal> {

    boolean existsByTipoIdentificacionAndNumeroIdentificacion(TipoIdentificacion tipoIdentificacion,
                                                              String numeroIdentificacion);

    boolean existsByTipoIdentificacionAndNumeroIdentificacionAndIdNot(TipoIdentificacion tipoIdentificacion,
                                                                      String numeroIdentificacion, long id);

    long countByCargoOrganigrama_IdCargo(String cargoId);

    @Query("select i.cargoOrganigrama.idCargo, count(i) from IntegrantePersonal i where i.cargoOrganigrama is not null group by i.cargoOrganigrama.idCargo")
    List<Object[]> contarOcupantesPorCargo();

    List<IntegrantePersonal> findByUsuarioId(Long usuarioId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from IntegrantePersonal i where i.id = :id")
    Optional<IntegrantePersonal> findByIdForUpdate(@Param("id") Long id);

    /**
     * Find integrantes by nombre containing the given text (case insensitive)
     */
    List<IntegrantePersonal> findByNombresContainingIgnoreCase(String nombres);

    /**
     * Find integrantes by apellidos containing the given text (case insensitive)
     */
    List<IntegrantePersonal> findByApellidosContainingIgnoreCase(String apellidos);

    /**
     * Find integrantes by nombre or apellidos containing the given text (case insensitive) with pagination
     */
    @Query("""
            SELECT i
            FROM IntegrantePersonal i
            WHERE :searchText IS NULL
               OR :searchText = ''
               OR LOWER(i.nombres) LIKE LOWER(CONCAT('%', :searchText, '%'))
               OR LOWER(i.apellidos) LIKE LOWER(CONCAT('%', :searchText, '%'))
               OR LOWER(i.numeroIdentificacion) LIKE LOWER(CONCAT('%', :searchText, '%'))
            """)
    Page<IntegrantePersonal> findByNombresOrApellidosContainingIgnoreCase(@Param("searchText") String searchText, Pageable pageable);

    /**
     * Find integrantes by departamento
     */
    List<IntegrantePersonal> findByDepartamento(IntegrantePersonal.Departamento departamento);

    /**
     * Find integrantes by estado
     */
    List<IntegrantePersonal> findByEstado(IntegrantePersonal.Estado estado);
}
