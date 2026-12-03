package pa.tramites.portal.documentos.app;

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
 * Revision programada de vigencias (HU-068): marca VENCIDO los adjuntos cuyo documento ya vencio (si el requisito exige
 * vigencia) y reactiva los que dejaron de estarlo. Recorre todos los bufetes activos; es idempotente. La aprobacion
 * bloqueada por documento vencido se aplica en la F8; aqui solo se DETECTA y se refleja el estado.
 */
@Service
public class VigenciaDocumentosService {

    private static final Logger LOG = LoggerFactory.getLogger(VigenciaDocumentosService.class);

    private final EjecutorTenant ejecutor;
    private final BufeteService bufetes;
    private final AdjuntoRepositorio adjuntos;
    private final AuditoriaService auditoria;

    public VigenciaDocumentosService(EjecutorTenant ejecutor, BufeteService bufetes, AdjuntoRepositorio adjuntos,
                                     AuditoriaService auditoria) {
        this.ejecutor = ejecutor;
        this.bufetes = bufetes;
        this.adjuntos = adjuntos;
        this.auditoria = auditoria;
    }

    /** Sincroniza todos los bufetes activos; devuelve cuantos adjuntos cambiaron de estado. */
    public int sincronizarTodos() {
        List<BufeteRepositorio.Resumen> lista = ejecutor.comoProveedor(UUID.randomUUID(), bufetes::listarParaProveedor);
        int total = 0;
        for (BufeteRepositorio.Resumen b : lista) {
            if (b.activo()) {
                total += ejecutor.enBufete(b.id(), null, () -> sincronizar(b.id()));
            }
        }
        if (total > 0) {
            LOG.info("Vigencia de documentos: {} adjuntos actualizados", total);
        }
        return total;
    }

    private int sincronizar(UUID bufeteId) {
        int cambiados = adjuntos.sincronizarVigencia(bufeteId, null);
        if (cambiados > 0) {
            auditoria.registrar(bufeteId, AuditoriaService.ACTOR_SISTEMA, null, Acciones.ADJUNTO_VENCIDO, "BUFETE", bufeteId,
                    Map.of("adjuntosActualizados", cambiados));
        }
        return cambiados;
    }
}
