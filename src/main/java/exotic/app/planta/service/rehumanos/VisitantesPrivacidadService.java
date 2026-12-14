package exotic.app.planta.service.rehumanos;

import exotic.app.planta.model.organizacion.personal.VisitantesConfiguracion;
import exotic.app.planta.model.organizacion.personal.dto.VisitanteDTOs.Configuracion;
import exotic.app.planta.model.organizacion.personal.dto.VisitanteDTOs.AvisoFirmaSalida;
import exotic.app.planta.model.organizacion.personal.dto.VisitanteDTOs.GuardarConfiguracionRequest;
import exotic.app.planta.repo.personal.VisitantesConfiguracionRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Clock;
import java.util.HexFormat;

/** Avisos de ingreso y firma de salida; no reutiliza consentimientos de Usuarios. */
@Service
@Transactional(readOnly = true)
public class VisitantesPrivacidadService {
    private static final String RESPONSABLE = "Laboratorios Novum S.A.S.";
    private static final String AUTORIZACION_DATOS = "Soy mayor de edad y autorizo el tratamiento de mis datos para las finalidades informadas.";
    private static final String AUTORIZACION_FIRMA = "Autorizo guardar y consultar la imagen de mi firma, tratada como dato sensible, como constancia de este registro. Puedo continuar sin firmar. Al firmar confirmo los datos registrados.";
    private static final String AUTORIZACION_FIRMA_SALIDA = "Autorizo guardar y consultar la imagen de mi firma, tratada como dato sensible, como constancia de mi salida de la planta en la fecha y hora informadas. Puedo registrar la salida sin firmar. Esta imagen no certifica ni autentica por sí sola mi identidad.";
    private static final AvisoFirmaSalida AVISO_FIRMA_SALIDA = new AvisoFirmaSalida(
            "salida-" + sha256(AUTORIZACION_FIRMA_SALIDA).substring(0, 24), AUTORIZACION_FIRMA_SALIDA);
    private final Aviso avisoEntorno;
    private final VisitantesConfiguracionRepo configuracionRepo;
    private final Clock applicationClock;

    public VisitantesPrivacidadService(@Value("${VISITANTES_POLITICA_DATOS_URL:}") String politicaUrl,
                                      @Value("${VISITANTES_CONTACTO_DATOS:}") String contacto,
                                      @Value("${VISITANTES_TELEFONO_DATOS:}") String telefono,
                                      VisitantesConfiguracionRepo configuracionRepo,
                                      Clock applicationClock) {
        this.configuracionRepo = configuracionRepo;
        this.applicationClock = applicationClock;
        politicaUrl = politicaUrl.strip(); contacto = contacto.strip(); telefono = telefono.strip();
        boolean disponible = urlSegura(politicaUrl) && textoValido(contacto, 200) && textoValido(telefono, 60);
        String texto = disponible ? RESPONSABLE + " recolecta, conserva y consulta estos datos para registrar su visita "
                + "y apoyar el control de ingreso a planta. Puede consultar gratis sus datos, conocer su uso, actualizarlos o rectificarlos, "
                + "pedir prueba de autorización y solicitar revocatoria o supresión cuando proceda. Puede presentar consultas o reclamos "
                + "ante Novum y quejas ante la SIC. Responsable y consultas o reclamos: "
                + contacto + " · Tel. " + telefono + "." : "";
        String version = disponible ? "visitas-" + sha256(texto + "\n" + politicaUrl + "\n" + AUTORIZACION_DATOS + "\n" + AUTORIZACION_FIRMA).substring(0, 24) : "";
        avisoEntorno = new Aviso(disponible, version, texto, disponible ? politicaUrl : "",
                AUTORIZACION_DATOS, AUTORIZACION_FIRMA, "");
    }

    public Configuracion obtenerConfiguracion() { return aConfiguracion(exigirConfiguracion()); }

    @Transactional
    public Configuracion guardarConfiguracion(GuardarConfiguracionRequest request, String actorUsername) {
        if (request == null || request.version() < 0) throw new IllegalArgumentException("Configuracion requerida.");
        String responsable = normalizar(request.responsable(), 160, false);
        String contacto = normalizar(request.contacto(), 200, false);
        String telefono = normalizar(request.telefono(), 60, false);
        String politicaTexto = normalizar(request.politicaTexto(), 12000, true);
        String actor = normalizar(actorUsername, 255, false);
        if (actor.isBlank()) throw new IllegalArgumentException("Usuario requerido.");
        if (request.habilitado() && (responsable.isBlank() || contacto.isBlank()
                || telefono.isBlank() || politicaTexto.isBlank())) {
            throw new IllegalArgumentException("Complete todos los campos antes de habilitar el registro.");
        }
        VisitantesConfiguracion configuracion = exigirConfiguracion();
        if (configuracion.getVersion() != request.version()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        configuracion.actualizar(request.habilitado(), responsable, contacto, telefono, politicaTexto,
                applicationClock.instant(), actor);
        // @Version checks the version again in SQL when concurrent requests read the same row.
        return aConfiguracion(configuracionRepo.saveAndFlush(configuracion));
    }

    public Aviso obtenerAviso() {
        VisitantesConfiguracion configuracion = exigirConfiguracion();
        // Once saved in Administration, disabling the registration must never restore the environment fallback.
        if (configuracion.getActualizadoEn() == null) return avisoEntorno;
        if (!configuracion.isHabilitado()) {
            return new Aviso(false, "", "", "", AUTORIZACION_DATOS, AUTORIZACION_FIRMA, "");
        }
        String texto = "Responsable: " + configuracion.getResponsable() + ". Consultas o reclamos: "
                + configuracion.getContacto() + " · Tel. " + configuracion.getTelefono() + ".";
        String politicaTexto = configuracion.getPoliticaTexto();
        String version = "visitas-" + sha256(texto + "\n" + politicaTexto + "\n"
                + AUTORIZACION_DATOS + "\n" + AUTORIZACION_FIRMA).substring(0, 24);
        return new Aviso(true, version, texto, "", AUTORIZACION_DATOS, AUTORIZACION_FIRMA, politicaTexto);
    }

    public Aviso exigirAceptacion(Boolean acepta, String version) {
        Aviso aviso = obtenerAviso();
        if (!aviso.disponible()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        if (!Boolean.TRUE.equals(acepta) || !aviso.version().equals(version)) {
            throw new IllegalArgumentException("Revise el aviso vigente y autorice el tratamiento de datos.");
        }
        return aviso;
    }

    /** La recepcion puede cerrar visitas aunque el autorregistro publico este deshabilitado. */
    public AvisoFirmaSalida obtenerAvisoFirmaSalida() { return AVISO_FIRMA_SALIDA; }

    public AvisoFirmaSalida exigirVersionFirmaSalida(String version) {
        if (!AVISO_FIRMA_SALIDA.version().equals(version)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Revise la autorización vigente de firma de salida antes de continuar.");
        }
        return AVISO_FIRMA_SALIDA;
    }

    private VisitantesConfiguracion exigirConfiguracion() {
        return configuracionRepo.findById(1L).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
    }

    private static Configuracion aConfiguracion(VisitantesConfiguracion configuracion) {
        return new Configuracion(configuracion.getVersion(), configuracion.isHabilitado(),
                configuracion.getResponsable(), configuracion.getContacto(), configuracion.getTelefono(),
                configuracion.getPoliticaTexto(), configuracion.getActualizadoEn(), configuracion.getActualizadoPor());
    }

    private static String normalizar(String valor, int maximo, boolean multilinea) {
        if (valor == null) throw new IllegalArgumentException("Texto requerido.");
        String texto = Normalizer.normalize(valor, Normalizer.Form.NFC).replaceAll("\\p{Zs}", " ");
        if (multilinea) texto = texto.replace("\r\n", "\n").replace('\r', '\n')
                .replace('\u2028', '\n').replace('\u2029', '\n');
        if (texto.codePoints().anyMatch(c -> Character.getType(c) == Character.FORMAT
                || (!multilinea && (Character.getType(c) == Character.LINE_SEPARATOR
                || Character.getType(c) == Character.PARAGRAPH_SEPARATOR))
                || (Character.isISOControl(c) && !(multilinea && (c == '\n' || c == '\t'))))) {
            throw new IllegalArgumentException("El texto contiene caracteres no permitidos.");
        }
        texto = texto.strip();
        if (texto.codePointCount(0, texto.length()) > maximo) {
            throw new IllegalArgumentException("Longitud de texto invalida.");
        }
        return texto;
    }

    private static boolean textoValido(String texto, int maximo) {
        return !texto.isBlank() && texto.length() <= maximo
                && texto.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT);
    }

    private static boolean urlSegura(String texto) {
        try {
            URI uri = URI.create(texto);
            return textoValido(texto, 1000) && "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (IllegalArgumentException e) { return false; }
    }

    private static String sha256(String texto) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 no disponible", e); }
    }

    public record Aviso(boolean disponible, String version, String texto, String politicaUrl,
                        String autorizacionDatos, String autorizacionFirma, String politicaTexto) {
        public String textoAceptado() {
            String politica = politicaTexto.isBlank() ? politicaUrl : "\n" + politicaTexto;
            return texto + "\nPolítica de tratamiento: " + politica + "\n" + autorizacionDatos;
        }
    }
}
