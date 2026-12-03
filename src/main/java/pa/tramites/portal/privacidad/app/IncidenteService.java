package pa.tramites.portal.privacidad.app;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.privacidad.app.PrivacidadRepositorio.CambioIncidente;
import pa.tramites.portal.privacidad.app.PrivacidadRepositorio.NuevoIncidente;
import pa.tramites.portal.privacidad.dominio.EstadoIncidente;
import pa.tramites.portal.privacidad.dominio.Impacto;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Incidente;
import pa.tramites.portal.privacidad.dominio.ReglasPrivacidad;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * HU-128 (PRI-07..09): registro de incidentes de seguridad del bufete. Conserva responsable, impacto, medidas y fechas
 * sin ampliar la exposicion: el titulo, la descripcion y las medidas no admiten datos personales reconocibles. Cada
 * alta y cambio queda en la auditoria encadenada (solo identificadores y estado, nunca el texto).
 */
@Service
@Transactional
public class IncidenteService {

    private static final String OBJETO = "INCIDENTE";

    /** Alta (PRI-07). {@code responsableId} nulo = quien registra. */
    public record Alta(String titulo, String descripcion, Impacto impacto, String medidas, UUID responsableId,
                       OffsetDateTime detectadoEn) { }

    /** Cambio (PRI-09): estado, impacto, medidas, responsable y fechas de contencion/cierre. */
    public record Cambio(EstadoIncidente estado, Impacto impacto, String medidas, UUID responsableId,
                         OffsetDateTime contenidoEn, OffsetDateTime cerradoEn) { }

    private final PrivacidadRepositorio repo;
    private final AuditoriaService auditoria;

    public IncidenteService(PrivacidadRepositorio repo, AuditoriaService auditoria) {
        this.repo = repo;
        this.auditoria = auditoria;
    }

    public Incidente registrar(UsuarioSesion u, Alta a) {
        sinDatosPersonales("titulo", a.titulo());
        sinDatosPersonales("descripcion", a.descripcion());
        sinDatosPersonales("medidas", a.medidas());
        OffsetDateTime ahora = OffsetDateTime.now();
        if (a.detectadoEn().isAfter(ahora.plusMinutes(5))) {
            throw ApiException.invalido("FECHA_FUTURA", "La fecha de detección no puede estar en el futuro");
        }
        UUID responsable = a.responsableId() == null ? u.usuarioId() : a.responsableId();
        responsableValido(u, responsable);
        UUID id = repo.insertarIncidente(u.bufeteId(), u.usuarioId(), new NuevoIncidente(a.titulo().trim(),
                a.descripcion().trim(), a.impacto(), vacioANulo(a.medidas()), responsable, a.detectadoEn()));
        auditoria.registrarDe(u, Acciones.INCIDENTE_REGISTRADO, OBJETO, id, Map.of("impacto", a.impacto().name()));
        return obtener(u, id);
    }

    @Transactional(readOnly = true)
    public List<Incidente> listar(UsuarioSesion u, EstadoIncidente estado) {
        return repo.incidentes(u.bufeteId(), estado);
    }

    @Transactional(readOnly = true)
    public Incidente obtener(UsuarioSesion u, UUID id) {
        return repo.incidente(u.bufeteId(), id).orElseThrow(ApiException::noEncontrado);
    }

    public Incidente actualizar(UsuarioSesion u, UUID id, Cambio c, int revision) {
        Incidente actual = obtener(u, id);
        if (actual.estado() == EstadoIncidente.CERRADO) {
            throw ApiException.conflicto("INCIDENTE_CERRADO", "El incidente está cerrado y no admite cambios");
        }
        if (c.estado().ordinal() < actual.estado().ordinal()) {
            throw ApiException.invalido("TRANSICION_INVALIDA", "Un incidente no vuelve a un estado anterior");
        }
        sinDatosPersonales("medidas", c.medidas());
        UUID responsable = c.responsableId() == null ? actual.responsable().id() : c.responsableId();
        responsableValido(u, responsable);
        OffsetDateTime ahora = OffsetDateTime.now();
        OffsetDateTime contenido = fechaContencion(actual, c, ahora);
        OffsetDateTime cerrado = fechaCierre(c, ahora);
        String medidas = c.medidas() != null ? vacioANulo(c.medidas()) : actual.medidas();
        if (c.estado() == EstadoIncidente.CERRADO && medidas == null) {
            throw ApiException.invalido("MEDIDAS_REQUERIDAS", "Para cerrar el incidente indique las medidas tomadas");
        }
        noAnteriorADeteccion(actual, contenido);
        noAnteriorADeteccion(actual, cerrado);
        Impacto impacto = c.impacto() != null ? c.impacto() : actual.impacto();
        int filas = repo.actualizarIncidente(u.bufeteId(), id,
                new CambioIncidente(c.estado(), impacto, medidas, responsable, contenido, cerrado), revision);
        if (filas == 0) {
            throw ApiException.conflictoRevision(actual.revision());
        }
        auditoria.registrarDe(u, Acciones.INCIDENTE_ACTUALIZADO, OBJETO, id,
                Map.of("estado", c.estado().name(), "impacto", impacto.name()));
        return obtener(u, id);
    }

    private void responsableValido(UsuarioSesion u, UUID responsable) {
        if (!repo.esMiembroActivo(u.bufeteId(), responsable)) {
            throw ApiException.invalido("RESPONSABLE_INVALIDO", "El responsable debe ser un miembro activo del bufete");
        }
    }

    private static void sinDatosPersonales(String campo, String texto) {
        List<String> hallados = ReglasPrivacidad.datosPersonalesEn(texto);
        if (!hallados.isEmpty()) {
            throw ApiException.invalido("DATOS_PERSONALES",
                    "No incluya datos personales en el registro del incidente (" + String.join(", ", hallados)
                            + "): describa el hecho sin identificar a personas")
                    .con("campo", campo);
        }
    }

    /** Al dejar ABIERTO, la contencion se fecha (la indicada, la previa o ahora). */
    private static OffsetDateTime fechaContencion(Incidente actual, Cambio c, OffsetDateTime ahora) {
        OffsetDateTime contenido = c.contenidoEn() != null ? c.contenidoEn() : actual.contenidoEn();
        return contenido == null && c.estado() != EstadoIncidente.ABIERTO ? ahora : contenido;
    }

    private static OffsetDateTime fechaCierre(Cambio c, OffsetDateTime ahora) {
        if (c.estado() != EstadoIncidente.CERRADO) {
            return null;
        }
        return c.cerradoEn() != null ? c.cerradoEn() : ahora;
    }

    private static void noAnteriorADeteccion(Incidente actual, OffsetDateTime fecha) {
        if (fecha != null && fecha.isBefore(actual.detectadoEn())) {
            throw ApiException.invalido("FECHA_ANTERIOR",
                    "Las fechas de contención y cierre no pueden ser anteriores a la detección");
        }
    }

    private static String vacioANulo(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
