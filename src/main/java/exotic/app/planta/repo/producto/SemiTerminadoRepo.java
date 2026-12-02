package exotic.app.planta.repo.producto;

import exotic.app.planta.model.producto.Producto;
import exotic.app.planta.model.producto.SemiTerminado;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SemiTerminadoRepo extends JpaRepository<SemiTerminado, String>, JpaSpecificationExecutor<SemiTerminado> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SemiTerminado s where s.productoId = :id")
    java.util.Optional<SemiTerminado> findByIdForMpsUpdate(@Param("id") String id);

    @Query("""
        select s from SemiTerminado s where s.requiereOrdenFabricacion=true
        and (:search='' or (:tipo='ID' and lower(s.productoId) like lower(concat('%',:search,'%')))
          or (:tipo='NOMBRE' and lower(s.nombre) like lower(concat('%',:search,'%'))))
        order by lower(s.nombre),s.productoId
        """)
    Page<SemiTerminado> buscarPickerMps(@Param("search") String search,@Param("tipo") String tipo,Pageable pageable);

    interface CatalogoAreaProjection {
        String getProductoId();
        String getNombre();
        String getTipoUnidades();
    }

    // Proyeccion ligera: incluye tanto semiterminados con OF como etapas integradas.
    @Query("""
            SELECT s.productoId AS productoId, s.nombre AS nombre, s.tipoUnidades AS tipoUnidades
            FROM SemiTerminado s
            WHERE LOWER(s.nombre) LIKE LOWER(CONCAT('%', :search, '%'))
               OR LOWER(s.productoId) LIKE LOWER(CONCAT('%', :search, '%'))
            """)
    Page<CatalogoAreaProjection> buscarCatalogoArea(@Param("search") String search, Pageable pageable);

    @EntityGraph(attributePaths = {"insumos", "insumos.producto"})
    List<SemiTerminado> findByInsumos_Producto(Producto producto);

    @Query(value = """
            SELECT * FROM productos p
            WHERE p.tipo_producto = 'S'
              AND similarity(p.nombre, :nombre) >= :threshold
            ORDER BY similarity(p.nombre, :nombre) DESC
            """,
            countQuery = """
            SELECT count(*) FROM productos p
            WHERE p.tipo_producto = 'S'
              AND similarity(p.nombre, :nombre) >= :threshold
            """,
            nativeQuery = true)
    Page<SemiTerminado> searchByNombreFuzzy(@Param("nombre") String nombre,
                                            @Param("threshold") double threshold,
                                            Pageable pageable);

    @Query("""
            SELECT s FROM SemiTerminado s
            WHERE s.requiereOrdenFabricacion = true
              AND (:search IS NULL OR :search = ''
                   OR LOWER(s.productoId) LIKE LOWER(CONCAT('%', :search, '%'))
                   OR LOWER(s.nombre) LIKE LOWER(CONCAT('%', :search, '%')))
            """)
    Page<SemiTerminado> buscarElegiblesOrdenFabricacion(
            @Param("search") String search,
            Pageable pageable);

}
