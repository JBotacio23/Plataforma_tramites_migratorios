package pa.tramites.portal.verificaciones.infra;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pa.tramites.portal.verificaciones.app.CaducarComprobacionesService;

/** Disparador diario de la caducidad de comprobaciones (cron {@code app.verificaciones.caducidad-cron}; {@code -} lo desactiva). */
@Component
public class CaducarComprobacionesJob {

    private final CaducarComprobacionesService servicio;

    public CaducarComprobacionesJob(CaducarComprobacionesService servicio) {
        this.servicio = servicio;
    }

    @Scheduled(cron = "${app.verificaciones.caducidad-cron:0 45 3 * * *}", zone = "America/Panama")
    public void programada() {
        servicio.caducarTodos();
    }
}
