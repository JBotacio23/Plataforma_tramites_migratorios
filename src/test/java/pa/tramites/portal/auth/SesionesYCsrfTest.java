package pa.tramites.portal.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/** HU-120 (cerrar sesion activa / sesiones), HU-119 (cambio de clave Argon2id) y CSRF por cookie (PLANIFICACION 6.1, sin HU propia). */
@Tag("HU-120")
@Tag("HU-119")
class SesionesYCsrfTest extends ApiTestBase {

    private Cuenta abogado() {
        return escenario().crearMiembro(escenario().crearBufete("Bufete Cierre " + UUID.randomUUID()), "cierre", Rol.ABOGADO);
    }

    @Test
    void logoutInvalidaLaSesionEnElServidor() {
        Cuenta c = abogado();
        ApiClient api = sesion(c);
        String cookie = api.cookie("TM_SESION");
        assertThat(api.post("/api/v1/auth/logout", null).status()).isEqualTo(204);
        assertThat(api.get("/api/v1/auth/sesion").status()).isEqualTo(401);
        // Aunque alguien conserve la cookie robada, la sesion ya no existe en el servidor.
        ApiClient ladron = cliente();
        ladron.ponerCookie("TM_SESION", cookie);
        assertThat(ladron.get("/api/v1/auth/sesion").status()).isEqualTo(401);
        assertThat(Escenario.contar("select count(*) from portal.spring_session where principal_name = ?", c.id().toString())).isZero();
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where actor_id = ? and accion = 'LOGOUT'", c.id()))
                .isEqualTo(1);
    }

    @Test
    void sesionesActivasSeListanYSePuedeCerrarOtraPropia() {
        Cuenta c = abogado();
        ApiClient pc = sesion(c);
        ApiClient telefono = sesion(c);
        Resp lista = pc.get("/api/v1/auth/sesiones");
        assertThat(lista.status()).isEqualTo(200);
        assertThat(lista.json()).hasSize(2);
        String actual = null;
        String otra = null;
        for (var s : lista.json()) {
            if (s.path("actual").asBoolean()) {
                actual = s.path("id").asText();
            } else {
                otra = s.path("id").asText();
            }
            assertThat(s.path("creadaEn").asText()).isNotBlank();
            assertThat(s.path("expiraEn").asText()).isNotBlank();
        }
        assertThat(actual).isNotNull();
        assertThat(otra).isNotNull().matches("[0-9a-f]{32}");
        assertThat(lista.body()).doesNotContain(pc.cookie("TM_SESION")).doesNotContain(telefono.cookie("TM_SESION"));

        assertThat(pc.delete("/api/v1/auth/sesiones/" + otra).status()).isEqualTo(204);
        assertThat(telefono.get("/api/v1/auth/sesion").status()).as("la otra sesion se cerro").isEqualTo(401);
        assertThat(pc.get("/api/v1/auth/sesion").status()).isEqualTo(200);
        assertThat(pc.delete("/api/v1/auth/sesiones/" + otra).status()).as("ya no existe").isEqualTo(404);
        assertThat(pc.delete("/api/v1/auth/sesiones/no-es-un-id").status()).isEqualTo(422);
        // Cerrar la propia sesion actual por su id tambien funciona y deja el cliente sin sesion.
        assertThat(pc.delete("/api/v1/auth/sesiones/" + actual).status()).isEqualTo(204);
        assertThat(pc.get("/api/v1/auth/sesion").status()).isEqualTo(401);
    }

    @Test
    void sinCabeceraCsrfLasEscriturasSeRechazanYConElLaAceptan() {
        Cuenta c = abogado();
        ApiClient api = sesion(c);
        Resp sin = api.postSinCsrf("/api/v1/auth/logout", null);
        assertThat(sin.status()).isEqualTo(403);
        assertThat(sin.codigo()).isEqualTo("CSRF_INVALIDO");
        assertThat(api.get("/api/v1/auth/sesion").status()).as("el rechazo no cierra la sesion").isEqualTo(200);
        Resp malo = api.enviar("POST", "/api/v1/auth/logout", null, false, Map.of("X-XSRF-TOKEN", "token-falso"));
        assertThat(malo.status()).isEqualTo(403);
        assertThat(api.post("/api/v1/auth/logout", null).status()).isEqualTo(204);
        // Tambien el login publico exige token CSRF (evita login CSRF).
        Resp loginSinToken = cliente().postSinCsrf("/api/v1/auth/login", Map.of("email", c.email(), "clave", c.clave()));
        assertThat(loginSinToken.status()).isEqualTo(403);
    }

    @Test
    void endpointCsrfEntregaLaCabeceraYElTokenLegibleDesdeJs() {
        ApiClient api = cliente();
        Resp r = api.get("/api/v1/auth/csrf");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json().path("cabecera").asText()).isEqualTo("X-XSRF-TOKEN");
        assertThat(r.json().path("token").asText()).isNotBlank().isEqualTo(api.cookie("XSRF-TOKEN"));
    }

    @Test
    void cambiarClaveExigeLaActualAplicaPoliticaYCierraLasDemasSesiones() {
        Cuenta c = abogado();
        ApiClient esta = sesion(c);
        ApiClient otra = sesion(c);
        String nueva = "Clave-Cambiada-Segura-31";

        Resp mala = esta.post("/api/v1/auth/clave", Map.of("claveActual", "no-es-la-actual", "claveNueva", nueva));
        assertThat(mala.status()).isEqualTo(422);
        assertThat(mala.codigo()).isEqualTo("CLAVE_ACTUAL_INCORRECTA");
        Resp debil = esta.post("/api/v1/auth/clave", Map.of("claveActual", c.clave(), "claveNueva", "123"));
        assertThat(debil.status()).isEqualTo(422);
        assertThat(debil.codigo()).isEqualTo("CLAVE_DEBIL");
        assertThat(debil.json().path("campos").get(0).path("campo").asText()).isEqualTo("claveNueva");

        Resp ok = esta.post("/api/v1/auth/clave", Map.of("claveActual", c.clave(), "claveNueva", nueva));
        assertThat(ok.status()).as(ok.body()).isEqualTo(204);
        assertThat(esta.get("/api/v1/auth/sesion").status()).as("la sesion actual continua").isEqualTo(200);
        assertThat(otra.get("/api/v1/auth/sesion").status()).as("las demas sesiones se cierran").isEqualTo(401);
        assertThat(cliente().login(c.email(), c.clave()).status()).isEqualTo(401);
        assertThat(cliente().login(c.email(), nueva).status()).isEqualTo(200);
        String hash = (String) Escenario.escalar("select password_hash from portal.miembro where usuario_id = ?", c.id());
        assertThat(hash).startsWith("$argon2id$").doesNotContain(nueva);
    }

    @Test
    void proveedorTambienCambiaSuClave() {
        Cuenta p = escenario().crearProveedor("prov-clave");
        ApiClient api = sesion(p);
        Resp ok = api.post("/api/v1/auth/clave", Map.of("claveActual", p.clave(), "claveNueva", "Clave-Proveedor-Nueva-5"));
        assertThat(ok.status()).as(ok.body()).isEqualTo(204);
        assertThat(cliente().login(p.email(), "Clave-Proveedor-Nueva-5").status()).isEqualTo(200);
    }
}
