package pa.tramites.portal.verificaciones.app;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.bufete.app.BufeteRepositorio;
import pa.tramites.portal.bufete.app.BufeteService;
import pa.tramites.portal.notificaciones.app.NotificacionService;
import pa.tramites.portal.notificaciones.dominio.Aviso;
import pa.tramites.portal.notificaciones.dominio.TipoNotificacion;
import pa.tramites.portal.seguridad.EjecutorTenant;
import pa.tramites.portal.verificaciones.app.VerificacionRepositorio.Caducada;

/**
 * Vigencia de las comprobaciones (HU-086): una comprobacion COINCIDE cuya vigencia termino pasa a CADUCADA (conserva
 * su estado previo en el historial) y avisa al responsable. Una comprobacion caducada bloquea la aprobacion y no
 * se trata como "No coincide". Recorre todos los bufetes activos; es idempotente.
 */
@Service
public class CaducarComprobacionesService {

    private static final Logger LOG = LoggerFactory.getLogger(CaducarComprobacionesService.class);

    private final EjecutorTenant ejecutor;
    private final BufeteService bufetes;
    private final VerificacionRepositorio repo;
    private final NotificacionService avisos;
    private final AuditoriaService auditoria;

    public CaducarComprobacionesService(EjecutorTenant ejecutor, BufeteService bufetes, VerificacionRepositorio repo,
                                        NotificacionService avisos, AuditoriaService auditoria) {
        this.ejecutor = ejecutor;
        this.bufetes = bufetes;
        this.repo = repo;
        this.avisos = avisos;
        this.auditoria = auditoria;
    }

    /** Caduca las vencidas de todos los bufetes activos; devuelve cuantas. */
    public int caducarTodos() {
        List<BufeteRepositorio.Resumen> lista = ejecutor.comoProveedor(UUID.randomUUID(), bufetes::listarParaProveedor);
        int total = 0;
        for (BufeteRepositorio.Resumen b : lista) {
            if (b.activo()) {
                total += ejecutor.enBufete(b.id(), null, () -> caducar(b.id()));
            }
        }
        if (total > 0) {
            LOG.info("Vigencia de comprobaciones: {} caducadas", total);
        }
        return total;
    }

    /** Caduca las vencidas de un bufete (la sesion ya tiene su contexto). */
    public int caducar(UUID bufeteId) {
        List<Caducada> caducadas = repo.caducarVencidas(bufeteId);
        for (Caducada c : caducadas) {
            avisos.avisar(new Aviso(bufeteId, c.responsableId(), TipoNotificacion.COMPROBACION_CADUCADA,
                    "Comprobación caducada: " + c.expedienteCodigo(),
                    "La comprobación «" + c.requisitoNombre() + "» del expediente " + c.expedienteCodigo()
                            + " caducó; vuelva a comprobar antes de aprobar.", "EXPEDIENTE", c.expedienteId(),
                    "CADUCADA:" + c.consultaId()));
        }
        if (!caducadas.isEmpty()) {
            auditoria.registrar(bufeteId, AuditoriaService.ACTOR_SISTEMA, null, Acciones.COMPROBACIONES_CADUCADAS, "BUFETE",
                    bufeteId, Map.of("cantidad", caducadas.size()));
        }
        return caducadas.size();
    }
}
