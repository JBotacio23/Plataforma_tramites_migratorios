package pa.tramites.portal.integraciones.infra;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pa.tramites.portal.integraciones.app.AdaptadorEntidad;
import pa.tramites.portal.integraciones.app.RegistroFicticioRepositorio;

/** Adaptadores TE / CSS / RP (simulados y marcadores reales) y el ejecutor de las llamadas con timeout. */
@Configuration
public class IntegracionesConfig {

    @Bean
    AdaptadorEntidad adaptadorSimuladoTE(RegistroFicticioRepositorio registro) {
        return new AdaptadorSimulado("TE", registro);
    }

    @Bean
    AdaptadorEntidad adaptadorSimuladoCSS(RegistroFicticioRepositorio registro) {
        return new AdaptadorSimulado("CSS", registro);
    }

    @Bean
    AdaptadorEntidad adaptadorSimuladoRP(RegistroFicticioRepositorio registro) {
        return new AdaptadorSimulado("RP", registro);
    }

    @Bean
    AdaptadorEntidad adaptadorRealTE() {
        return new AdaptadorRealPendiente("TE");
    }

    @Bean
    AdaptadorEntidad adaptadorRealCSS() {
        return new AdaptadorRealPendiente("CSS");
    }

    @Bean
    AdaptadorEntidad adaptadorRealRP() {
        return new AdaptadorRealPendiente("RP");
    }
}
