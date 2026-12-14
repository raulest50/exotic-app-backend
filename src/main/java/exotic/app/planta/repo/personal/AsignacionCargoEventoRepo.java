package exotic.app.planta.repo.personal;

import exotic.app.planta.model.organizacion.personal.AsignacionCargoEvento;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AsignacionCargoEventoRepo extends JpaRepository<AsignacionCargoEvento, Long> {
    Page<AsignacionCargoEvento> findByEmpleadoIdOrderByIdDesc(Long empleadoId, Pageable pageable);
}
