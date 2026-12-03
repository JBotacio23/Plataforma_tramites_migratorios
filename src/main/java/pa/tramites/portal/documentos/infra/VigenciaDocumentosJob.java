package pa.tramites.portal.documentos.infra;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pa.tramites.portal.documentos.app.VigenciaDocumentosService;

/** Disparador diario de la revision de vigencias (cron {@code app.documentos.vigencia-cron}; {@code -} lo desactiva). */
@Component
public class VigenciaDocumentosJob {

    private final VigenciaDocumentosService servicio;

    public VigenciaDocumentosJob(VigenciaDocumentosService servicio) {
        this.servicio = servicio;
    }

    @Scheduled(cron = "${app.documentos.vigencia-cron:0 30 3 * * *}", zone = "America/Panama")
    public void programada() {
        servicio.sincronizarTodos();
    }
}
