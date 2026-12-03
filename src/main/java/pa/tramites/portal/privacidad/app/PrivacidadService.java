package pa.tramites.portal.privacidad.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.privacidad.app.PrivacidadRepositorio.Ejecucion;
import pa.tramites.portal.privacidad.app.PrivacidadRepositorio.NuevaSolicitud;
import pa.tramites.portal.privacidad.dominio.AccionRetencion;
import pa.tramites.portal.privacidad.dominio.EstadoSolicitud;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Politica;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.PoliticaRetencion;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.ResultadoRetencion;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Solicitud;
import pa.tramites.portal.privacidad.dominio.ReglasPrivacidad;
import pa.tramites.portal.privacidad.dominio.TipoDato;
import pa.tramites.portal.privacidad.dominio.TipoSolicitud;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * HU-N02 = HU-125 + HU-126 (PRI-01..06). Retencion: el bufete define por tipo de dato si se borra, se conserva por
 * obligacion legal o se anonimiza; el simulacro solo cuenta y la ejecucion real nunca toca la auditoria. Solicitudes
 * de derechos: se valida la legitimacion, el plazo se cuenta en dias habiles y la respuesta queda trazada. Los plazos
 * legales estan "a validar" con asesoria legal (Ley 81 de 2019): el portal no inventa valores.
 */
@Service
@Transactional
public class PrivacidadService {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String OBJ_SOLICITUD = "SOLICITUD_DERECHOS";
    private static final String OBJ_RETENCION = "RETENCION";
    private static final String K_RESULTADO = "resultado";
    private static final String K_NOTA = "nota";
    private static final String AVISO = "Los plazos y bases legales de conservación están a validar con asesoría legal "
            + "(Ley 81 de 2019). El portal no propone plazos por defecto ni borra la auditoría.";

    /** PRI-04. {@code clienteId} opcional (la solicitud puede venir de alguien que no es cliente). */
    public record AltaSolicitud(UUID clienteId, TipoSolicitud tipo, String solicitante, String legitimacion,
                                boolean legitimacionVerificada, LocalDate recibidaEn) { }

    /** PRI-06: respuesta (RESPONDIDA o RECHAZADA). Responder favorablemente exige legitimacion verificada. */
    public record Respuesta(EstadoSolicitud estado, String respuesta, Boolean legitimacionVerificada) { }

    /** PRI-02: un renglon por tipo de dato. {@code revision} 0 o nula = alta. */
    public record CambioPolitica(TipoDato tipoDato, AccionRetencion accion, Integer plazoMeses, String baseLegal,
                                 Boolean aValidar, Integer revision) { }

    private final PrivacidadRepositorio repo;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    /** Respaldo cuando el bufete no tiene plazo propio (siempre lo tiene: DEFAULT 10 en portal.bufete). */
    private final int diasHabiles;

    public PrivacidadService(PrivacidadRepositorio repo, AuditoriaService auditoria, ObjectMapper json,
                             @Value("${app.privacidad.derechos-plazo-dias-habiles:10}") int diasHabiles) {
        this.repo = repo;
        this.auditoria = auditoria;
        this.json = json;
        this.diasHabiles = diasHabiles;
    }

    private static LocalDate hoy() {
        return LocalDate.now(PANAMA);
    }

    // ===== HU-126 =====

    public Solicitud registrarSolicitud(UsuarioSesion u, AltaSolicitud a) {
        LocalDate recibida = a.recibidaEn() == null ? hoy() : a.recibidaEn();
        if (recibida.isAfter(hoy())) {
            throw ApiException.invalido("FECHA_FUTURA", "La fecha de recepción no puede estar en el futuro");
        }
        if (a.clienteId() != null && !repo.existeCliente(u.bufeteId(), a.clienteId())) {
            throw ApiException.invalido("CLIENTE_INVALIDO", "El cliente no pertenece a este bufete");
        }
        Integer delBufete = repo.plazoDerechos(u.bufeteId());
        int plazo = delBufete == null ? diasHabiles : delBufete;
        LocalDate vence = ReglasPrivacidad.venceEnDiasHabiles(recibida, plazo);
        UUID id = repo.insertarSolicitud(u.bufeteId(), u.usuarioId(), new NuevaSolicitud(a.clienteId(), a.tipo(),
                a.solicitante().trim(), a.legitimacion().trim(), a.legitimacionVerificada(), recibida, vence));
        auditoria.registrarDe(u, Acciones.SOLICITUD_DERECHOS_REGISTRADA, OBJ_SOLICITUD, id,
                Map.of("tipo", a.tipo().name(), "venceEn", vence.toString(), "diasHabiles", plazo));
        return obtenerSolicitud(u, id);
    }

    @Transactional(readOnly = true)
    public List<Solicitud> solicitudes(UsuarioSesion u, EstadoSolicitud estado) {
        return repo.solicitudes(u.bufeteId(), estado, hoy());
    }

    @Transactional(readOnly = true)
    public Solicitud obtenerSolicitud(UsuarioSesion u, UUID id) {
        return repo.solicitud(u.bufeteId(), id, hoy()).orElseThrow(ApiException::noEncontrado);
    }

    public Solicitud enTramite(UsuarioSesion u, UUID id, int revision) {
        Solicitud s = obtenerSolicitud(u, id);
        if (s.estado() != EstadoSolicitud.RECIBIDA) {
            throw ApiException.conflicto("SOLICITUD_NO_RECIBIDA", "Solo una solicitud recibida pasa a trámite");
        }
        if (repo.marcarEnTramite(u.bufeteId(), id, revision) == 0) {
            throw ApiException.conflictoRevision(s.revision());
        }
        return obtenerSolicitud(u, id);
    }

    public Solicitud responder(UsuarioSesion u, UUID id, Respuesta r, int revision) {
        Solicitud s = obtenerSolicitud(u, id);
        if (s.estado() == EstadoSolicitud.RESPONDIDA || s.estado() == EstadoSolicitud.RECHAZADA) {
            throw ApiException.conflicto("SOLICITUD_CERRADA", "La solicitud ya fue respondida");
        }
        if (r.estado() != EstadoSolicitud.RESPONDIDA && r.estado() != EstadoSolicitud.RECHAZADA) {
            throw ApiException.invalido("ESTADO_INVALIDO", "La respuesta debe ser RESPONDIDA o RECHAZADA");
        }
        boolean verificada = r.legitimacionVerificada() != null ? r.legitimacionVerificada() : s.legitimacionVerificada();
        if (r.estado() == EstadoSolicitud.RESPONDIDA && !verificada) {
            throw ApiException.invalido("LEGITIMACION_NO_VERIFICADA",
                    "Verifique la legitimación del solicitante antes de entregar o modificar datos");
        }
        if (repo.responderSolicitud(u.bufeteId(), id, r.estado(), r.respuesta().trim(), verificada, u.usuarioId(),
                revision) == 0) {
            throw ApiException.conflictoRevision(s.revision());
        }
        auditoria.registrarDe(u, Acciones.SOLICITUD_DERECHOS_RESPONDIDA, OBJ_SOLICITUD, id,
                Map.of("estado", r.estado().name(), "dentroDePlazo", !hoy().isAfter(s.venceEn())));
        return obtenerSolicitud(u, id);
    }

    // ===== HU-125 =====

    @Transactional(readOnly = true)
    public PoliticaRetencion politica(UsuarioSesion u) {
        return new PoliticaRetencion(repo.politicas(u.bufeteId()), AVISO);
    }

    public PoliticaRetencion guardarPolitica(UsuarioSesion u, List<CambioPolitica> cambios) {
        if (cambios == null || cambios.isEmpty()) {
            throw ApiException.invalido("SIN_CAMBIOS", "Indique al menos un tipo de dato");
        }
        for (CambioPolitica c : cambios) {
            if (c.accion() != AccionRetencion.CONSERVAR_LEGAL && c.plazoMeses() == null) {
                throw ApiException.invalido("PLAZO_REQUERIDO",
                        "Borrar o anonimizar exige un plazo en meses (" + c.tipoDato() + ")");
            }
            boolean aValidar = c.aValidar() == null || c.aValidar();
            int filas = repo.guardarPolitica(u.bufeteId(), c.tipoDato(), c.accion(), c.plazoMeses(),
                    c.baseLegal() == null || c.baseLegal().isBlank() ? null : c.baseLegal().trim(), aValidar,
                    u.usuarioId(), c.revision());
            if (filas == 0) {
                throw ApiException.conflicto("POLITICA_CAMBIADA",
                        "La política de " + c.tipoDato() + " cambió mientras la editaba; recargue e intente de nuevo");
            }
            Map<String, Object> detalle = new LinkedHashMap<>();
            detalle.put("tipoDato", c.tipoDato().name());
            detalle.put("accion", c.accion().name());
            detalle.put("plazoMeses", c.plazoMeses());
            auditoria.registrarDe(u, Acciones.RETENCION_POLITICA_ACTUALIZADA, OBJ_RETENCION, null, detalle);
        }
        return politica(u);
    }

    /**
     * PRI-03. El simulacro cuenta, por tipo de dato con politica de BORRAR o ANONIMIZAR, los registros que ya superan
     * el plazo. La ejecucion real solo esta habilitada para los avisos leidos (unico borrado seguro sin cascadas); el
     * resto se informa como "requiere procedimiento validado". La auditoria nunca se toca.
     */
    public ResultadoRetencion ejecutar(UsuarioSesion u, boolean simulacro) {
        List<Map<String, Object>> detalle = new ArrayList<>();
        for (Politica p : repo.politicas(u.bufeteId())) {
            Map<String, Object> fila = new LinkedHashMap<>();
            fila.put("tipoDato", p.tipoDato().name());
            if (!p.definida()) {
                fila.put(K_RESULTADO, "SIN_POLITICA");
            } else if (p.accion() == AccionRetencion.CONSERVAR_LEGAL) {
                fila.put(K_RESULTADO, "CONSERVAR");
            } else if (p.tipoDato() == TipoDato.SESION) {
                fila.put(K_RESULTADO, "AUTOMATICO");
                fila.put(K_NOTA, "Las sesiones vencen solas por inactividad y duración máxima");
            } else {
                long n = repo.candidatos(u.bufeteId(), p.tipoDato(), p.plazoMeses());
                fila.put("candidatos", n);
                if (simulacro) {
                    fila.put(K_RESULTADO, "SIMULADO");
                } else if (p.tipoDato() == TipoDato.NOTIFICACION && p.accion() == AccionRetencion.BORRAR) {
                    fila.put("borrados", repo.borrarNotificacionesLeidas(u.bufeteId(), p.plazoMeses()));
                    fila.put(K_RESULTADO, "EJECUTADO");
                } else {
                    fila.put(K_RESULTADO, "REQUIERE_PROCEDIMIENTO");
                    fila.put(K_NOTA, "No se ejecuta desde el portal: requiere un procedimiento validado legalmente");
                }
            }
            detalle.add(fila);
        }
        Map<String, Object> resumen = new LinkedHashMap<>();
        resumen.put("tipos", detalle);
        resumen.put("auditoria", "La auditoría no se modifica");
        Ejecucion e = repo.registrarEjecucion(u.bufeteId(), simulacro, aJson(resumen), u.usuarioId());
        auditoria.registrarDe(u, simulacro ? Acciones.RETENCION_SIMULADA : Acciones.RETENCION_EJECUTADA,
                OBJ_RETENCION, e.id(), Map.of("simulacro", simulacro));
        return new ResultadoRetencion(e.id(), simulacro, resumen, e.ejecutadaEn());
    }

    private String aJson(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("No se pudo serializar el resumen", ex);
        }
    }
}
