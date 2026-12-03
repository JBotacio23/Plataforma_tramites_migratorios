package pa.tramites.portal.notificaciones.infra;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.comun.Cifrado;
import pa.tramites.portal.notificaciones.app.Mensajero;

/** Entrega "por pantalla": guarda el enlace cifrado (AES-GCM) en {@code mensaje_saliente}; la UI lo muestra una vez. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class MensajeroPantalla implements Mensajero {

    private final JdbcClient jdbc;
    private final Cifrado cifrado;

    public MensajeroPantalla(JdbcClient jdbc, Cifrado cifrado) {
        this.jdbc = jdbc;
        this.cifrado = cifrado;
    }

    @Override
    public UUID entregar(UUID bufeteId, Tipo tipo, String destinatario, String enlace, OffsetDateTime expiraEn) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO portal.mensaje_saliente (mensaje_id, bufete_id, tipo, destinatario, enlace_cifrado, expira_en,
                                                     entregado_via)
                VALUES (:id, :bufete, :tipo, CAST(:destinatario AS citext), :enlace, :expira, 'PANTALLA')""")
                .param("id", id)
                .param("bufete", bufeteId)
                .param("tipo", tipo.name())
                .param("destinatario", destinatario)
                .param("enlace", cifrado.cifrar(enlace))
                .param("expira", expiraEn)
                .update();
        return id;
    }
}
