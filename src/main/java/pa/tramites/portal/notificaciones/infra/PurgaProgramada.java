package pa.tramites.portal.notificaciones.infra;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Destruye los enlaces cifrados de mensajes vencidos y elimina tokens de recuperacion antiguos. */
@Component
public class PurgaProgramada {

    private static final Logger LOG = LoggerFactory.getLogger(PurgaProgramada.class);

    private final JdbcClient jdbc;

    public PurgaProgramada(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT2M")
    public void programada() {
        purgar();
    }

    /** Ejecuta la purga y devuelve cuantos registros afecto. */
    public int purgar() {
        int n = jdbc.sql("select portal.fn_purgar_expirados()").query(Integer.class).single();
        if (n > 0) {
            LOG.info("Purga de mensajes y tokens vencidos: {} registros", n);
        }
        return n;
    }
}
