package pa.tramites.portal.config;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * Beans transversales: propiedades, reloj, hash de contrasenas (Argon2id) y orden de la gestion transaccional.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(AppProperties.class)
// La transaccion es el consejo EXTERIOR; TenantTransactionAspect (LOWEST_PRECEDENCE) corre dentro de ella.
@EnableTransactionManagement(proxyTargetClass = true, order = Ordered.LOWEST_PRECEDENCE - 100)
public class AplicacionConfig {

    /** Parametros Argon2id: sal 16 B, hash 32 B, paralelismo 1, memoria 19 MiB, 2 iteraciones (minimo OWASP). */
    public static final int ARGON2_SAL = 16;
    public static final int ARGON2_HASH = 32;
    public static final int ARGON2_PARALELISMO = 1;
    public static final int ARGON2_MEMORIA_KIB = 19456;
    public static final int ARGON2_ITERACIONES = 2;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new Argon2PasswordEncoder(ARGON2_SAL, ARGON2_HASH, ARGON2_PARALELISMO, ARGON2_MEMORIA_KIB,
                ARGON2_ITERACIONES);
    }

    @Bean
    Clock reloj() {
        return Clock.systemUTC();
    }
}
