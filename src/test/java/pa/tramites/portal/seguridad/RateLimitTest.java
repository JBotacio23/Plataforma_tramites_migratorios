package pa.tramites.portal.seguridad;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;

/** HU-122: limite de tasa por IP (Bucket4j) en los endpoints publicos de credenciales/tokens; 429 con Retry-After. */
@Tag("HU-122")
@TestPropertySource(properties = "app.limites.auth-por-minuto=6")
class RateLimitTest extends ApiTestBase {

    @Test
    void superadoElLimiteLosEndpointsPublicosDeAutenticacionResponden429() {
        ApiClient api = cliente();
        api.get("/api/v1/auth/csrf");
        Resp ultima = null;
        int limitadas = 0;
        for (int i = 0; i < 10; i++) {
            ultima = api.post("/api/v1/auth/recuperacion/solicitar", Map.of("email", "x" + i + "@prueba.invalid"));
            if (ultima.status() == 429) {
                limitadas++;
            }
        }
        assertThat(limitadas).as("a partir del 7.o intento").isEqualTo(4);
        assertThat(ultima.status()).isEqualTo(429);
        assertThat(ultima.codigo()).isEqualTo("LIMITE_EXCEDIDO");
        assertThat(ultima.cabecera("Retry-After")).matches("\\d+");
        assertThat(ultima.cabecera("Content-Type")).startsWith("application/problem+json");
        // El login comparte el mismo cubo por IP.
        assertThat(api.login("otro@prueba.invalid", "cualquier-clave-123").status()).isEqualTo(429);
        // Los endpoints no publicos de credenciales no se ven afectados.
        assertThat(api.get("/api/v1/auth/csrf").status()).isEqualTo(200);
        assertThat(api.post("/api/v1/invitaciones/" + UUID.randomUUID() + "/aceptar",
                Map.of("nombreCompleto", "X", "clave", "Clave-Larga-Segura-1")).status()).isEqualTo(429);
    }
}
