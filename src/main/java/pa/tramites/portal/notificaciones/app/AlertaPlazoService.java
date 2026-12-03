package pa.tramites.portal.notificaciones.app;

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
import pa.tramites.portal.seguridad.EjecutorTenant;

/**
 * Job de plazos cercanos (HU-030): para cada bufete activo genera un aviso al responsable y al titular de cada
 * expediente no cerrado cuya fecha limite cae entre hoy y hoy + umbral del bufete. La deduplicacion es por
 * (usuario, expediente, fecha limite): ejecutar el job N veces no duplica avisos; si la fecha cambia, avisa de nuevo.
 */
@Service
public class AlertaPlazoService {

    private static final Logger LOG = LoggerFactory.getLogger(AlertaPlazoService.class);

    private final EjecutorTenant ejecutor;
    private final BufeteService bufetes;
    private final NotificacionRepositorio repo;
    private final AuditoriaService auditoria;

    public AlertaPlazoService(EjecutorTenant ejecutor, BufeteService bufetes, NotificacionRepositorio repo,
                              AuditoriaService auditoria) {
        this.ejecutor = ejecutor;
        this.bufetes = bufetes;
        this.repo = repo;
        this.auditoria = auditoria;
    }

    /** Recorre todos los bufetes activos; devuelve la cantidad de avisos NUEVOS generados. */
    public int generarTodos() {
        List<BufeteRepositorio.Resumen> lista = ejecutor.comoProveedor(UUID.randomUUID(), bufetes::listarParaProveedor);
        int total = 0;
        for (BufeteRepositorio.Resumen b : lista) {
            if (b.activo()) {
                total += ejecutor.enBufete(b.id(), null, () -> generarDeBufete(b.id()));
            }
        }
        if (total > 0) {
            LOG.info("Alertas de plazo: {} avisos nuevos", total);
        }
        return total;
    }

    private int generarDeBufete(UUID bufeteId) {
        int umbral = bufetes.obtenerUmbral(bufeteId);
        int nuevas = repo.generarAlertasPlazo(bufeteId, umbral);
        if (nuevas > 0) {
            auditoria.registrar(bufeteId, AuditoriaService.ACTOR_SISTEMA, null, Acciones.ALERTA_PLAZO_GENERADA, "BUFETE",
                    bufeteId, Map.of("nuevas", nuevas, "umbralDias", umbral));
        }
        return nuevas;
    }
}
