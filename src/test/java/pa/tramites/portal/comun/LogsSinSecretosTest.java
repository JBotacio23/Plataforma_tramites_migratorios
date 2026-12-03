package pa.tramites.portal.comun;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/**
 * HU-127 / criterio F2-5: los logs de un recorrido completo (login fallido y correcto, invitacion, recuperacion,
 * cambio de clave) no contienen contrasenas, tokens ni correos completos.
 */
@Tag("HU-127")
@Tag("HU-123")
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {"logging.level.pa.tramites.portal=DEBUG", "logging.level.org.springframework.web=DEBUG",
    "logging.level.org.springframework.security=DEBUG"})
class LogsSinSecretosTest extends ApiTestBase {

    @Test
    void ningunLogContieneClavesTokensNiCorreosCompletos(CapturedOutput salida) {
        UUID b = escenario().crearBufete("Bufete Logs " + UUID.randomUUID());
        Cuenta admin = escenario().crearMiembro(b, "admin", Rol.ADMINISTRADOR);
        Cuenta abg = escenario().crearMiembro(b, "abg", Rol.ABOGADO);
        String claveErronea = "Clave-Erronea-Que-No-Debe-Verse-" + UUID.randomUUID();
        String claveNueva = "Clave-Nueva-Que-Tampoco-Debe-Verse-" + UUID.randomUUID();
        String correoInvitado = "invitado-logs-" + UUID.randomUUID().toString().substring(0, 8) + "@prueba.invalid";

        ApiClient anonimo = cliente();
        anonimo.login(abg.email(), claveErronea);
        anonimo.login("no-existe-" + UUID.randomUUID() + "@prueba.invalid", claveErronea);
        ApiClient api = sesion(admin);
        String tokenInvitacion = api.post("/api/v1/equipo/invitaciones", Map.of("email", correoInvitado, "roles", List.of("AUDITOR")))
                .json().path("enlace").asText();
        tokenInvitacion = tokenInvitacion.substring(tokenInvitacion.indexOf("token=") + 6);
        String tokenRecuperacion = api.post("/api/v1/equipo/miembros/" + abg.id() + "/enlace-recuperacion", null)
                .json().path("url").asText();
        tokenRecuperacion = tokenRecuperacion.substring(tokenRecuperacion.indexOf("token=") + 6);
        anonimo.post("/api/v1/invitaciones/" + tokenInvitacion + "/aceptar",
                Map.of("nombreCompleto", "Invitado Logs", "clave", claveNueva));
        anonimo.post("/api/v1/auth/recuperacion/restablecer", Map.of("token", tokenRecuperacion, "claveNueva", claveNueva + "-2"));
        anonimo.login(abg.email(), abg.clave()); // la clave fue restablecida: el login falla sin filtrar nada
        api.post("/api/v1/auth/clave", Map.of("claveActual", admin.clave(), "claveNueva", claveNueva + "-3"));

        String log = salida.getAll();
        assertThat(log).as("se genero salida de log para inspeccionar").isNotBlank();
        assertThat(log).doesNotContain(claveErronea).doesNotContain(claveNueva).doesNotContain(admin.clave())
                .doesNotContain(abg.clave()).doesNotContain(tokenInvitacion).doesNotContain(tokenRecuperacion)
                .doesNotContain(admin.email()).doesNotContain(abg.email()).doesNotContain(correoInvitado);
        assertThat(log).doesNotContain("$argon2id$");
    }
}
