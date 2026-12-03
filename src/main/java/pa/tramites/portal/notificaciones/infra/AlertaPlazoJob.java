package pa.tramites.portal.notificaciones.infra;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pa.tramites.portal.notificaciones.app.AlertaPlazoService;

/**
 * Disparador programado de las alertas de plazo (HU-030). Cron configurable en {@code app.alertas.cron} (por defecto
 * cada hora al minuto 10; {@code -} lo desactiva, p. ej. en pruebas). La logica y su deduplicacion viven en
 * {@link AlertaPlazoService}.
 */
@Component
public class AlertaPlazoJob {

    private final AlertaPlazoService servicio;

    public AlertaPlazoJob(AlertaPlazoService servicio) {
        this.servicio = servicio;
    }

    @Scheduled(cron = "${app.alertas.cron:0 10 * * * *}", zone = "America/Panama")
    public void programada() {
        servicio.generarTodos();
    }
}
