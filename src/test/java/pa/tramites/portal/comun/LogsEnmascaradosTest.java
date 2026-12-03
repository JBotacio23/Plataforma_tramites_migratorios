package pa.tramites.portal.comun;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.core.joran.spi.JoranException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** HU-127: la configuracion real de logback-spring.xml produce JSON y enmascara datos sensibles. */
@Tag("HU-127")
@ExtendWith(OutputCaptureExtension.class)
class LogsEnmascaradosTest {

    @Test
    void logbackEmiteJsonSinCorreosNiCredenciales(CapturedOutput salida) throws JoranException {
        LoggerContext contexto = new LoggerContext();
        contexto.setMDCAdapter(new ch.qos.logback.classic.util.LogbackMDCAdapter());
        JoranConfigurator configurador = new JoranConfigurator();
        configurador.setContext(contexto);
        configurador.doConfigure(getClass().getResource("/logback-spring.xml"));
        Logger log = contexto.getLogger("prueba");

        log.info("login de ana.perez@bufete.com.pa con password=Clave12345 pasaporte: PA1234567");
        contexto.stop();

        assertThat(salida.getOut()).contains("\"message\":\"login de [correo] con password=*** pasaporte: ***\"");
        assertThat(salida.getOut()).doesNotContain("ana.perez", "Clave12345", "PA1234567");
    }
}
