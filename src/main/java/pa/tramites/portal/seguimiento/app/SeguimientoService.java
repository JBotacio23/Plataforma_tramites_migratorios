package pa.tramites.portal.seguimiento.app;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.IdempotenciaService;
import pa.tramites.portal.comun.IdempotenciaService.Resultado;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.poder.app.PermisoActuar;
import pa.tramites.portal.poder.dominio.PoderVistas.PuedeActuar;
import pa.tramites.portal.seguimiento.app.SeguimientoRepositorio.BaseSeguimiento;
import pa.tramites.portal.seguimiento.dominio.ReglasSeguimiento;
import pa.tramites.portal.seguimiento.dominio.SeguimientoVistas;
import pa.tramites.portal.seguimiento.dominio.SeguimientoVistas.ActuacionVista;
import pa.tramites.portal.seguimiento.dominio.SeguimientoVistas.LineaActuaciones;
import pa.tramites.portal.seguimiento.dominio.SeguimientoVistas.ResultadoActuacion;
import pa.tramites.portal.seguimiento.dominio.TipoActuacion;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Seguimiento ante el SNM (SNM-01/02; HU-029, 101..109; D04). Cada actuacion es un REGISTRO MANUAL del abogado
 * responsable: exige poder APROBADO, vigente y que cubra el acto ({@link PermisoActuar}, la misma regla que
 * {@code fn_puede_actuar} en el trigger), respeta la maquina de estados y la cronologia, y exige una referencia real
 * cuando corresponde. No se salta de borrador a presentado; las citas alimentan la agenda (EXP-08/11).
 */
@Service
@Transactional
public class SeguimientoService {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String OBJ_EXPEDIENTE = "EXPEDIENTE";
    private static final String C_FECHA = "fechaEfectiva";
    private static final String C_CITA = "fechaCita";
    private static final String C_REFERENCIA = "referencia";
    private static final String FACULTAD_PRESENTAR = "PRESENTAR_SOLICITUD";

    /** Peticion de SNM-01: fechas en ISO (solo fecha o fecha-hora con zona); la revision es la del expediente. */
    public record Solicitud(TipoActuacion tipo, String fechaEfectiva, String fechaCita, String referencia, String detalle,
                            Boolean requiereSubsanacion, Integer revision) { }

    private final SeguimientoRepositorio repo;
    private final AutorizacionRecurso autorizacion;
    private final PermisoActuar permisoActuar;
    private final IdempotenciaService idempotencia;
    private final AuditoriaService auditoria;

    public SeguimientoService(SeguimientoRepositorio repo, AutorizacionRecurso autorizacion, PermisoActuar permisoActuar,
                              IdempotenciaService idempotencia, AuditoriaService auditoria) {
        this.repo = repo;
        this.autorizacion = autorizacion;
        this.permisoActuar = permisoActuar;
        this.idempotencia = idempotencia;
        this.auditoria = auditoria;
    }

    // ===== SNM-01 =====

    public Resultado<ResultadoActuacion> registrar(UsuarioSesion u, UUID expedienteId, Solicitud s, int revision, String clave) {
        String ruta = "POST /expedientes/" + expedienteId + "/actuaciones";
        return idempotencia.ejecutar(u.usuarioId(), clave, ruta, s, ResultadoActuacion.class,
                () -> registrarInterno(u, expedienteId, s, revision));
    }

    private ResultadoActuacion registrarInterno(UsuarioSesion u, UUID expedienteId, Solicitud s, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelExpediente(expedienteId);
        autorizacion.exigir(Permiso.REGISTRAR_ACTUACION);
        BaseSeguimiento b = repo.base(bufete, expedienteId, true).orElseThrow(ApiException::noEncontrado);
        if (!u.usuarioId().equals(b.responsableId()) || !u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo el abogado responsable del caso registra actuaciones ante el SNM.");
        }
        if (s.tipo() == null) {
            throw ApiException.invalido("VALIDACION", "Indique el tipo de actuación.",
                    List.of(new ApiException.Campo("tipo", "Obligatorio")));
        }
        if (b.cerrado()) {
            throw ApiException.conflicto("EXPEDIENTE_CERRADO", ReglasSeguimiento.mensajeRechazo(Seguimiento.CERRADO, s.tipo()));
        }
        if (b.revision() != revision) {
            throw ApiException.conflictoRevision(b.revision());
        }
        TipoActuacion tipo = s.tipo();
        OffsetDateTime ahora = OffsetDateTime.now();
        OffsetDateTime fecha = fecha(s.fechaEfectiva(), C_FECHA, ahora);
        List<ApiException.Campo> errores = new ArrayList<>();
        String referencia = texto(s.referencia(), 200);
        String detalle = texto(s.detalle(), 500);
        OffsetDateTime cita = null;
        if (tipo == TipoActuacion.CITA) {
            cita = fechaHora(s.fechaCita(), C_CITA, errores);
            if (cita == null && errores.isEmpty()) {
                errores.add(new ApiException.Campo(C_CITA, "Obligatoria para registrar una cita"));
            }
        }
        boolean exigeReferencia = tipo == TipoActuacion.PRESENTACION || tipo == TipoActuacion.NOTIFICACION
                || tipo == TipoActuacion.RESOLUCION_FAVORABLE || tipo == TipoActuacion.RESOLUCION_DESFAVORABLE;
        if (exigeReferencia && referencia == null) {
            errores.add(new ApiException.Campo(C_REFERENCIA, "Obligatoria: es la referencia real que le dio el SNM, no se inventa"));
        }
        boolean requiereSubsanacion = Boolean.TRUE.equals(s.requiereSubsanacion());
        if (requiereSubsanacion && tipo != TipoActuacion.NOTIFICACION) {
            errores.add(new ApiException.Campo("requiereSubsanacion", "Solo una notificación del SNM puede exigir subsanar"));
        }
        if (!errores.isEmpty()) {
            throw ApiException.invalido("VALIDACION", "Revise los campos indicados.", errores);
        }
        if (fecha.isAfter(ahora.plusMinutes(1))) {
            throw ApiException.invalido("FECHA_FUTURA", "Una actuación no puede estar fechada en el futuro.",
                    List.of(new ApiException.Campo(C_FECHA, "Debe ser hoy o anterior")));
        }
        if (cita != null && cita.isBefore(fecha)) {
            throw ApiException.invalido("CITA_ANTERIOR", "La cita no puede ser anterior a la fecha de la actuación.",
                    List.of(new ApiException.Campo(C_CITA, "Debe ser igual o posterior a la fecha efectiva")));
        }
        // Maquina de estados: EN_TRAMITE imposible desde borrador, resolucion solo tras presentar, cierre solo tras resolver.
        String rechazo = ReglasSeguimiento.codigoRechazo(b.seguimiento(), tipo);
        if (rechazo != null) {
            throw ApiException.conflicto(rechazo, ReglasSeguimiento.mensajeRechazo(b.seguimiento(), tipo))
                    .con("seguimiento", b.seguimiento().name());
        }
        if (tipo == TipoActuacion.PRESENTACION && (b.versionAprobadaId() == null || b.fase() != Fase.LISTO_PARA_PRESENTAR)) {
            throw ApiException.conflicto("EXPEDIENTE_NO_LISTO",
                    "Solo se registra la presentación de un expediente aprobado por el revisor (listo para presentar).");
        }
        if (b.ultimaFecha() != null && fecha.isBefore(b.ultimaFecha())) {
            throw ApiException.conflicto("FECHA_FUERA_DE_ORDEN", "La actuación es anterior a la última registrada: la cronología no retrocede.")
                    .con("ultimaActuacion", b.ultimaFecha().toString());
        }
        if (tipo == TipoActuacion.PRESENTACION && b.aprobadaEn() != null
                && fecha.atZoneSameInstant(PANAMA).toLocalDate().isBefore(b.aprobadaEn().atZoneSameInstant(PANAMA).toLocalDate())) {
            throw ApiException.conflicto("FECHA_FUERA_DE_ORDEN", "La presentación no puede ser anterior a la aprobación interna del expediente.");
        }
        // D04: actuar exige poder vigente que cubra el acto; asignar un responsable no lo otorga.
        LocalDate dia = fecha.atZoneSameInstant(PANAMA).toLocalDate();
        PuedeActuar puede = permisoActuar.comprobar(expedienteId, dia, tipo == TipoActuacion.PRESENTACION ? FACULTAD_PRESENTAR : null);
        if (!puede.puede()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PODER_NO_VIGENTE",
                    "No hay un poder aprobado y vigente que habilite esta actuación; puede preparar el borrador, pero no actuar.")
                    .con("motivos", puede.motivos());
        }
        UUID id = UUID.randomUUID();
        UUID version = b.versionAprobadaId() != null ? b.versionAprobadaId() : b.versionActualId();
        repo.insertar(new SeguimientoRepositorio.Nueva(id, bufete, expedienteId, version, tipo, fecha, cita, referencia, detalle,
                puede.poderId(), requiereSubsanacion, u.usuarioId()));
        auditoria.registrarDe(u, Acciones.ACTUACION_SNM_REGISTRADA, OBJ_EXPEDIENTE, expedienteId,
                Map.of("tipo", tipo.name(), "fechaEfectiva", fecha.toString(), "tieneReferencia", referencia != null,
                        "requiereSubsanacion", requiereSubsanacion));
        BaseSeguimiento despues = repo.base(bufete, expedienteId, false).orElseThrow(ApiException::noEncontrado);
        ActuacionVista vista = repo.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
        return new ResultadoActuacion(vista, despues.seguimiento(), despues.fase(), despues.cerrado(), despues.revision());
    }

    // ===== SNM-02 =====

    @Transactional(readOnly = true)
    public LineaActuaciones linea(UsuarioSesion u, UUID expedienteId) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelExpediente(expedienteId);
        BaseSeguimiento b = repo.base(bufete, expedienteId, false).orElseThrow(ApiException::noEncontrado);
        boolean responsable = u.usuarioId().equals(b.responsableId()) && u.tieneRol(Rol.ABOGADO);
        PuedeActuar puede = responsable && !b.cerrado() ? permisoActuar.comprobar(expedienteId, null, null) : null;
        List<TipoActuacion> siguientes = b.cerrado() ? List.of() : ReglasSeguimiento.siguientes(b.seguimiento());
        boolean registrar = responsable && !b.cerrado() && puede != null && puede.puede()
                && !(b.seguimiento() == Seguimiento.NO_PRESENTADO && b.fase() != Fase.LISTO_PARA_PRESENTAR);
        return new LineaActuaciones(expedienteId, b.codigo(), b.fase(), b.seguimiento(), b.revision(), b.cerrado(),
                SeguimientoVistas.NOTA_MANUAL, siguientes, registrar, puede, repo.subsanacionSolicitada(bufete, expedienteId),
                repo.actuaciones(bufete, expedienteId));
    }

    // ===== internos =====

    /** Solo fecha: hoy = ahora; un dia pasado = mediodia de Panama. Fecha-hora con zona: tal cual. */
    private static OffsetDateTime fecha(String texto, String campo, OffsetDateTime ahora) {
        if (texto == null || texto.isBlank()) {
            return ahora;
        }
        String t = texto.trim();
        try {
            if (t.length() == 10) {
                LocalDate d = LocalDate.parse(t);
                return d.equals(ahora.atZoneSameInstant(PANAMA).toLocalDate()) ? ahora
                        : d.atTime(LocalTime.NOON).atZone(PANAMA).toOffsetDateTime();
            }
            return OffsetDateTime.parse(t);
        } catch (DateTimeException e) {
            throw ApiException.invalido("VALIDACION", "Revise los campos indicados.",
                    List.of(new ApiException.Campo(campo, "Use AAAA-MM-DD o una fecha-hora ISO con zona")));
        }
    }

    private static OffsetDateTime fechaHora(String texto, String campo, List<ApiException.Campo> errores) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        String t = texto.trim();
        try {
            return t.length() == 10 ? LocalDate.parse(t).atTime(LocalTime.of(9, 0)).atZone(PANAMA).toOffsetDateTime()
                    : OffsetDateTime.parse(t);
        } catch (DateTimeException e) {
            errores.add(new ApiException.Campo(campo, "Use AAAA-MM-DD o una fecha-hora ISO con zona"));
            return null;
        }
    }

    private static String texto(String valor, int max) {
        String t = valor == null ? "" : valor.trim();
        if (t.length() > max) {
            throw ApiException.invalido("VALIDACION", "Revise los campos indicados.",
                    List.of(new ApiException.Campo("texto", "Máximo " + max + " caracteres")));
        }
        return t.isEmpty() ? null : t;
    }
}
