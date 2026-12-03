package pa.tramites.portal.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.context.annotation.Import;
import org.junit.jupiter.api.AfterEach;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/**
 * Base de las pruebas de API: servidor real en puerto aleatorio + PostgreSQL 16 real (Testcontainers). Todas las
 * subclases comparten el mismo contexto de Spring (misma configuracion), asi que el arranque ocurre una sola vez.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(VigilanteContrato.class)
public abstract class ApiTestBase {

    /** HU-146: ninguna respuesta de error provocada por la prueba puede faltar en el contrato de la API. */
    @AfterEach
    void sinErroresFueraDelContrato() {
        assertThat(VigilanteContrato.diferencias()).as("errores no declarados en el contrato de la API").isEmpty();
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registry) {
        PostgresTestSupport.registrar(registry);
    }

    @LocalServerPort
    protected int puerto;

    @Autowired
    protected PasswordEncoder encoder;

    private Escenario escenario;

    protected synchronized Escenario escenario() {
        if (escenario == null) {
            escenario = new Escenario(encoder);
        }
        return escenario;
    }

    protected ApiClient cliente() {
        return new ApiClient(puerto);
    }

    /** Cliente con sesion iniciada para la cuenta (falla si el login no es 200). */
    protected ApiClient sesion(Cuenta cuenta) {
        ApiClient c = cliente();
        ApiClient.Resp r = c.login(cuenta.email(), cuenta.clave());
        if (r.status() != 200) {
            throw new IllegalStateException("Login de prueba fallido: " + r.status() + " " + r.body());
        }
        return c;
    }
}
