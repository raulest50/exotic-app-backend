package exotic.app.planta.service.commons;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import exotic.app.planta.config.AppTime;
import exotic.app.planta.dto.IdentificacionCambioDTOs;
import exotic.app.planta.dto.IdentificacionCambioDTOs.Documento;
import exotic.app.planta.model.commons.IdentificacionCambioEvento.Origen;
import exotic.app.planta.dto.IdentificacionCambioDTOs.Propagacion;
import exotic.app.planta.model.commons.IdentificacionCambioEvento;
import exotic.app.planta.model.commons.TipoIdentificacion;
import exotic.app.planta.model.organizacion.personal.DocTranDePersonal;
import exotic.app.planta.model.organizacion.personal.IntegrantePersonal;
import exotic.app.planta.model.users.ModuloSistema;
import exotic.app.planta.model.users.User;
import exotic.app.planta.model.users.UserAccessEvaluator;
import exotic.app.planta.repo.IdentificacionCambioEventoRepo;
import exotic.app.planta.repo.personal.DocTranDePersonalRepo;
import exotic.app.planta.repo.personal.IntegrantePersonalRepo;
import exotic.app.planta.repo.usuarios.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

import static org.springframework.http.HttpStatus.*;

/** Owns every document correction and the lock order shared with explicit account linking. */
@Service
@RequiredArgsConstructor
@Transactional
public class IdentificacionVinculadaService {
    private final UserRepository usuarios;
    private final IntegrantePersonalRepo integrantes;
    private final IdentificacionCambioEventoRepo cambios;
    private final DocTranDePersonalRepo documentos;
    private final EntityManager entityManager;
    private final ObjectMapper objectMapper;

    public record Estado(User usuario, IntegrantePersonal integrante) { }
    public record Vinculo(IntegrantePersonal integrante, User usuarioNuevo) { }

    public static final class ConflictoIdentificacion extends ResponseStatusException {
        private final IdentificacionCambioDTOs.Error respuesta;
        public ConflictoIdentificacion(String code, String detail, Propagacion propagacion) {
            super(CONFLICT, detail);
            this.respuesta = new IdentificacionCambioDTOs.Error(code, detail, propagacion);
        }
        public IdentificacionCambioDTOs.Error getRespuesta() { return respuesta; }
    }

    public static Documento normalizar(TipoIdentificacion tipo, String numero) {
        if (tipo == null || numero == null || numero.isBlank()) {
            throw new IllegalArgumentException("El tipo y número de identificación son obligatorios.");
        }
        String valor = numero.trim().toUpperCase(Locale.ROOT);
        String formato = tipo == TipoIdentificacion.PASAPORTE ? "[A-Z0-9]{1,30}" : "[0-9]{1,30}";
        if (!valor.matches(formato)) {
            throw new IllegalArgumentException(tipo == TipoIdentificacion.PASAPORTE
                    ? "El pasaporte debe contener entre 1 y 30 letras o números, sin espacios ni signos."
                    : "El número de identificación debe contener entre 1 y 30 dígitos, sin espacios ni signos.");
        }
        return new Documento(tipo, valor);
    }

    public User requireSource(User actor, Origen origen) {
        if (actor == null || actor.getId() == null) throw new ResponseStatusException(UNAUTHORIZED, "No autenticado.");
        User vigente = usuarios.findById(actor.getId()).orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, "La cuenta ya no existe."));
        entityManager.refresh(vigente);
        if (vigente.getEstado() != 1) throw new ResponseStatusException(FORBIDDEN, "La cuenta no está activa.");
        requireModule(vigente, origen);
        return vigente;
    }

    private void requireModule(User actor, Origen origen) {
        if ("master".equalsIgnoreCase(actor.getUsername()) || "super_master".equalsIgnoreCase(actor.getUsername())) return;
        ModuloSistema modulo = origen == Origen.USER ? ModuloSistema.USUARIOS : ModuloSistema.PERSONAL_PLANTA;
        String tab = origen == Origen.USER ? "GESTION_USUARIOS" : "CONSULTA";
        if (UserAccessEvaluator.tabNivel(actor, modulo, tab).orElse(0) < 1
                && UserAccessEvaluator.tabNivel(actor, modulo, "MAIN").orElse(0) < 1) {
            throw new ResponseStatusException(FORBIDDEN, "Para corregir esta identificación necesita acceso a "
                    + (origen == Origen.USER ? "Usuarios / Gestión de usuarios." : "Gestión Humana / Consulta de personal."));
        }
    }

    /** All account locks precede all worker locks. Refresh defeats stale persistence-context snapshots. */
    public Estado bloquearUsuario(Long usuarioId) {
        User usuario = lockUser(usuarioId);
        List<IntegrantePersonal> asociados = integrantes.findByUsuarioId(usuarioId);
        if (asociados.size() > 1) throw vinculoAmbiguo();
        IntegrantePersonal integrante = asociados.isEmpty() ? null : lockPersonal(asociados.getFirst().getId());
        if (integrante != null && !Objects.equals(usuarioId, usuarioId(integrante))) throw desactualizada();
        return new Estado(usuario, integrante);
    }

    public Estado bloquearPersonal(Long integranteId) {
        IntegrantePersonal antes = integrantes.findById(integranteId).orElseThrow(() -> noEncontrado("Integrante de personal no encontrado."));
        Long usuarioEsperado = usuarioId(antes);
        User usuario = usuarioEsperado == null ? null : lockUser(usuarioEsperado);
        IntegrantePersonal integrante = lockPersonal(integranteId);
        if (!Objects.equals(usuarioEsperado, usuarioId(integrante))) throw desactualizada();
        if (usuario != null) {
            List<IntegrantePersonal> asociados = integrantes.findByUsuarioId(usuario.getId());
            if (asociados.size() != 1 || asociados.getFirst().getId() != integrante.getId()) throw vinculoAmbiguo();
        }
        return new Estado(usuario, integrante);
    }

    /** Linking must use the same User→Personal order; no account may represent two workers. */
    public Vinculo bloquearVinculo(Long integranteId, Long nuevoUsuarioId) {
        IntegrantePersonal antes = integrantes.findById(integranteId).orElseThrow(() -> noEncontrado("Trabajador no encontrado."));
        Long anteriorUsuario = usuarioId(antes);
        TreeSet<Long> ids = new TreeSet<>();
        if (anteriorUsuario != null) ids.add(anteriorUsuario);
        if (nuevoUsuarioId != null) ids.add(nuevoUsuarioId);
        Map<Long, User> bloqueados = new LinkedHashMap<>();
        for (Long id : ids) bloqueados.put(id, lockUser(id));
        IntegrantePersonal integrante = lockPersonal(integranteId);
        if (!Objects.equals(anteriorUsuario, usuarioId(integrante))) throw desactualizada();
        User nuevo = nuevoUsuarioId == null ? null : bloqueados.get(nuevoUsuarioId);
        if (nuevo != null && !Objects.equals(anteriorUsuario, nuevoUsuarioId)) {
            if (integrantes.findByUsuarioId(nuevoUsuarioId).stream().anyMatch(e -> e.getId() != integrante.getId())) throw vinculoAmbiguo();
            Documento personalDoc = documento(integrante);
            Documento usuarioDoc = documento(nuevo);
            if (usuarioDoc.tipoIdentificacion() == null || usuarioDoc.numeroIdentificacion() == null
                    || !personalDoc.equals(usuarioDoc)) {
                throw new ConflictoIdentificacion("IDENTIFICACION_VINCULO_NO_COINCIDE",
                        "El tipo y número de identificación del trabajador y de la cuenta deben coincidir antes de vincularlos.", null);
            }
        }
        return new Vinculo(integrante, nuevo);
    }

    public void validarAltaUsuario(User usuario) {
        if (usuario.getId() != null) throw new IllegalArgumentException("La clave interna del usuario se genera automáticamente.");
        Documento nuevo = normalizar(usuario.getTipoIdentificacion(), usuario.getNumeroIdentificacion());
        validarUnicidad(nuevo, null, null, true, false);
        usuario.setTipoIdentificacion(nuevo.tipoIdentificacion());
        usuario.setNumeroIdentificacion(nuevo.numeroIdentificacion());
    }

    /** Participates in the caller's transaction, including remaining profile fields and all audit writes. */
    public void actualizar(Estado estado, Documento nuevo, Propagacion confirmacion, User actor, Origen origen) {
        User autorizado = requireSource(actor, origen);
        Documento usuarioAntes = estado.usuario() == null ? null : documento(estado.usuario());
        Documento personalAntes = estado.integrante() == null ? null : documento(estado.integrante());
        Documento origenAntes = origen == Origen.USER ? usuarioAntes : personalAntes;
        boolean vinculado = estado.usuario() != null && estado.integrante() != null;
        if (nuevo.equals(origenAntes) && (!vinculado || (nuevo.equals(usuarioAntes) && nuevo.equals(personalAntes)))) {
            if (confirmacion != null) throw desactualizada();
            return;
        }
        if (vinculado) requireModule(autorizado, origen == Origen.USER ? Origen.PERSONAL : Origen.USER);
        validarUnicidad(nuevo, estado.usuario() == null ? null : estado.usuario().getId(),
                estado.integrante() == null ? null : estado.integrante().getId(), estado.usuario() != null, estado.integrante() != null);
        if (vinculado) {
            Propagacion actual = new Propagacion(estado.usuario().getId(), estado.integrante().getId(), nombre(estado.usuario()),
                    nombre(estado.integrante()), usuarioAntes, personalAntes, nuevo);
            if (confirmacion == null) {
                throw new ConflictoIdentificacion("IDENTIFICACION_PROPAGACION_REQUERIDA",
                        "Esta corrección actualizará la identificación de la cuenta y del integrante vinculados. Revise y confirme ambos cambios.", actual);
            }
            if (!actual.equals(confirmacion)) throw desactualizada();
        } else if (confirmacion != null) {
            throw desactualizada();
        }

        if (estado.usuario() != null) {
            estado.usuario().setTipoIdentificacion(nuevo.tipoIdentificacion());
            estado.usuario().setNumeroIdentificacion(nuevo.numeroIdentificacion());
        }
        boolean cambiaPersonal = estado.integrante() != null && !nuevo.equals(personalAntes);
        if (cambiaPersonal) {
            estado.integrante().setTipoIdentificacion(nuevo.tipoIdentificacion());
            estado.integrante().setNumeroIdentificacion(nuevo.numeroIdentificacion());
            estado.integrante().setVersionAsignacionCargo(Math.addExact(estado.integrante().getVersionAsignacionCargo(), 1));
        }
        try {
            if (estado.usuario() != null) usuarios.saveAndFlush(estado.usuario());
            if (estado.integrante() != null) integrantes.saveAndFlush(estado.integrante());
            IdentificacionCambioEvento evento = new IdentificacionCambioEvento();
            evento.setUsuarioId(estado.usuario() == null ? null : estado.usuario().getId());
            evento.setIntegranteId(estado.integrante() == null ? null : estado.integrante().getId());
            evento.setActorId(autorizado.getId());
            evento.setActorUsername(autorizado.getUsername());
            evento.setOrigen(origen);
            evento.setCreadoEn(AppTime.now());
            evento.setValoresAnteriores(json(snapshot(estado, usuarioAntes, personalAntes)));
            evento.setValoresNuevos(json(snapshot(estado, estado.usuario() == null ? null : nuevo, estado.integrante() == null ? null : nuevo)));
            cambios.saveAndFlush(evento);
            if (cambiaPersonal) {
                documentos.save(DocTranDePersonal.crearDocumentoModificacion(estado.integrante(),
                        DocTranDePersonal.TipoDocTran.MODIFICACION_DATOS_PERSONALES,
                        "Corrección de identificación desde " + (origen == Origen.USER ? "Usuarios" : "Personal"),
                        json(personalAntes), json(nuevo), autorizado.getUsername()));
            }
        } catch (DataIntegrityViolationException failure) {
            throw traducirDuplicado(failure);
        }
    }

    public RuntimeException traducirDuplicado(DataIntegrityViolationException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && ("uq_users_documento".equals(violation.getConstraintName())
                    || "uq_integrante_personal_documento".equals(violation.getConstraintName()))) {
                return duplicada();
            }
        }
        return failure;
    }

    private void validarUnicidad(Documento documento, Long usuarioId, Long integranteId, boolean cuenta, boolean personal) {
        if (cuenta && (usuarioId == null
                ? usuarios.existsByTipoIdentificacionAndNumeroIdentificacion(documento.tipoIdentificacion(), documento.numeroIdentificacion())
                : usuarios.existsByTipoIdentificacionAndNumeroIdentificacionAndIdNot(documento.tipoIdentificacion(), documento.numeroIdentificacion(), usuarioId))) {
            throw duplicada();
        }
        if (personal && (integranteId == null
                ? integrantes.existsByTipoIdentificacionAndNumeroIdentificacion(documento.tipoIdentificacion(), documento.numeroIdentificacion())
                : integrantes.existsByTipoIdentificacionAndNumeroIdentificacionAndIdNot(documento.tipoIdentificacion(), documento.numeroIdentificacion(), integranteId))) {
            throw duplicada();
        }
    }

    private User lockUser(Long id) {
        User usuario = usuarios.findByIdForUpdate(id).orElseThrow(() -> noEncontrado("Cuenta de usuario no encontrada."));
        entityManager.refresh(usuario, LockModeType.PESSIMISTIC_WRITE);
        return usuario;
    }
    private IntegrantePersonal lockPersonal(Long id) {
        IntegrantePersonal integrante = integrantes.findByIdForUpdate(id).orElseThrow(() -> noEncontrado("Integrante de personal no encontrado."));
        entityManager.refresh(integrante, LockModeType.PESSIMISTIC_WRITE);
        return integrante;
    }
    private static Long usuarioId(IntegrantePersonal integrante) { return integrante.getUsuario() == null ? null : integrante.getUsuario().getId(); }
    private static Documento documento(User usuario) { return new Documento(usuario.getTipoIdentificacion(), usuario.getNumeroIdentificacion()); }
    private static Documento documento(IntegrantePersonal integrante) { return new Documento(integrante.getTipoIdentificacion(), integrante.getNumeroIdentificacion()); }
    private static String nombre(User usuario) { return usuario.getNombreCompleto() == null || usuario.getNombreCompleto().isBlank() ? usuario.getUsername() : usuario.getNombreCompleto(); }
    private static String nombre(IntegrantePersonal integrante) { return (integrante.getNombres() + " " + integrante.getApellidos()).trim(); }
    private Map<String, Object> snapshot(Estado estado, Documento usuario, Documento personal) {
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("usuarioId", estado.usuario() == null ? null : estado.usuario().getId());
        datos.put("integranteId", estado.integrante() == null ? null : estado.integrante().getId());
        datos.put("documentoUsuario", usuario); datos.put("documentoIntegrante", personal);
        return datos;
    }
    private String json(Object value) {
        try { return objectMapper.writeValueAsString(value); }
        catch (JsonProcessingException error) { throw new IllegalStateException("No se pudo registrar la evidencia de la corrección.", error); }
    }
    private static ConflictoIdentificacion duplicada() { return new ConflictoIdentificacion("IDENTIFICACION_DUPLICADA", "Ya existe otro registro con ese tipo y número de identificación.", null); }
    private static ConflictoIdentificacion desactualizada() { return new ConflictoIdentificacion("IDENTIFICACION_PROPAGACION_DESACTUALIZADA", "El vínculo o las identificaciones cambiaron. Recargue y vuelva a revisar la corrección.", null); }
    private static ConflictoIdentificacion vinculoAmbiguo() { return new ConflictoIdentificacion("IDENTIFICACION_VINCULO_AMBIGUO", "La cuenta está vinculada a más de un trabajador o a otro trabajador. Corrija el vínculo antes de continuar.", null); }
    private static ResponseStatusException noEncontrado(String mensaje) { return new ResponseStatusException(NOT_FOUND, mensaje); }
}
