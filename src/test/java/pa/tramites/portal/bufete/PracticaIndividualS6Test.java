package pa.tramites.portal.bufete;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/**
 * Sprint 6: practica individual (abogado independiente). Un solo abogado principal; la revision independiente la hace
 * un colega invitado con ABOGADO+REVISOR. D05 no cambia: el abogado no puede ser su propio revisor.
 */
@Tag("HU-157")
@Tag("HU-096")
class PracticaIndividualS6Test extends ApiTestBase {

    private static final String CLAVE = "Clave-Practica-Individual-77";
    private static final String UN_ABOGADO = "PRACTICA_INDIVIDUAL_UN_ABOGADO";

    private String aceptar(String enlace, String nombre) {
        String token = enlace.substring(enlace.indexOf("token=") + 6);
        Resp r = cliente().post("/api/v1/invitaciones/" + token + "/aceptar", Map.of("nombreCompleto", nombre, "clave", CLAVE));
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        return token;
    }

    private static JsonNode miembro(ApiClient admin, String email) {
        for (JsonNode m : admin.get("/api/v1/equipo/miembros").json().path("items")) {
            if (email.equalsIgnoreCase(m.path("email").asText())) {
                return m;
            }
        }
        throw new IllegalStateException("Sin miembro " + email);
    }

    @Test
    void unSoloAbogadoPrincipalYLaRevisionLaHaceUnColegaInvitado() {
        Cuenta prov = escenario().crearProveedor("prov-ind");
        ApiClient p = sesion(prov);
        String s = UUID.randomUUID().toString().substring(0, 8);
        String emailAbogado = "independiente-" + s + "@ind.invalid";
        String emailRevisor = "revisor-" + s + "@ind.invalid";

        // Alta por el proveedor: el administrador inicial es el propio abogado.
        Resp alta = p.post("/api/v1/proveedor/bufetes", Map.of("razonSocial", "Práctica " + s, "modo", "DEMOSTRACION",
                "adminEmail", emailAbogado, "tipoOrganizacion", "INDIVIDUAL"));
        assertThat(alta.status()).as(alta.body()).isEqualTo(201);
        assertThat(alta.json().at("/invitacion/roles").toString()).contains("ADMINISTRADOR").contains("ABOGADO");
        aceptar(alta.json().at("/invitacion/enlace").asText(), "Abogada Independiente");
        ApiClient abogado = cliente();
        Resp login = abogado.login(emailAbogado, CLAVE);
        assertThat(login.status()).isEqualTo(200);
        assertThat(login.json().at("/sesion/bufete/tipoOrganizacion").asText()).isEqualTo("INDIVIDUAL");

        // Un segundo abogado principal se rechaza al invitar.
        Resp otro = abogado.post("/api/v1/equipo/invitaciones",
                Map.of("email", "otro-" + s + "@ind.invalid", "roles", List.of("ABOGADO")));
        assertThat(otro.status()).as(otro.body()).isEqualTo(422);
        assertThat(otro.codigo()).isEqualTo(UN_ABOGADO);

        // El colega revisor (ABOGADO+REVISOR) si se admite.
        Resp inv = abogado.post("/api/v1/equipo/invitaciones",
                Map.of("email", emailRevisor, "roles", List.of("ABOGADO", "REVISOR")));
        assertThat(inv.status()).as(inv.body()).isEqualTo(201);
        aceptar(inv.json().path("enlace").asText(), "Revisor Invitado");

        // La BD impide convertirlo en un segundo abogado principal quitandole REVISOR.
        JsonNode rev = miembro(abogado, emailRevisor);
        Resp cambio = abogado.put("/api/v1/equipo/miembros/" + rev.path("id").asText() + "/roles",
                Map.of("roles", List.of("ABOGADO"), "revision", rev.path("revision").asInt()));
        assertThat(cambio.status()).as(cambio.body()).isEqualTo(422);
        assertThat(cambio.codigo()).isEqualTo(UN_ABOGADO);

        // D05 en la practica: el abogado no puede ser su propio revisor; el colega invitado si.
        UUID abogadoId = UUID.fromString(miembro(abogado, emailAbogado).path("id").asText());
        UUID revisorId = UUID.fromString(rev.path("id").asText());
        BufetePrueba.darIdoneidad(abogadoId);
        BufetePrueba.darIdoneidad(revisorId);
        UUID cliente = BufetePrueba.cliente(abogado, "Lucía", "Independiente " + s);
        UUID exp = BufetePrueba.expedienteId(abogado, cliente, BufetePrueba.MATRIMONIO);
        int revision = abogado.get("/api/v1/expedientes/" + exp).json().path("revision").asInt();
        Resp propio = abogado.post("/api/v1/expedientes/" + exp + "/revisor",
                Map.of("revisorId", abogadoId.toString(), "revision", revision));
        assertThat(propio.status()).isEqualTo(422);
        Resp colega = abogado.post("/api/v1/expedientes/" + exp + "/revisor",
                Map.of("revisorId", revisorId.toString(), "revision", revision));
        assertThat(colega.status()).as(colega.body()).isEqualTo(200);
    }

    @Test
    void unaFirmaSigueAdmitiendoVariosAbogados() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Firma S6");
        Resp inv = b.apiAdmin.post("/api/v1/equipo/invitaciones",
                Map.of("email", "tercero-" + UUID.randomUUID().toString().substring(0, 8) + "@firma.invalid",
                        "roles", List.of("ABOGADO")));
        assertThat(inv.status()).as(inv.body()).isEqualTo(201);
    }
}
