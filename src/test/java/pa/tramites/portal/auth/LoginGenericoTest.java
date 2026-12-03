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

/** HU-122 (limite de intentos, respuesta generica), HU-119 (login con Argon2id) y HU-110 (contexto de sesion). */
@Tag("HU-122")
@Tag("HU-119")
@Tag("HU-110")
class LoginGenericoTest extends ApiTestBase {

    private Cuenta abogado() {
        return escenario().crearMiembro(escenario().crearBufete("Bufete Login " + UUID.randomUUID()), "login", Rol.ABOGADO);
    }

    @Test
    void loginCorrectoCreaSesionYDevuelveContexto() {
        Cuenta c = abogado();
        ApiClient cliente = cliente();
        Resp r = cliente.login(c.email(), c.clave());
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(r.json().at("/sesion/email").asText()).isEqualTo(c.email());
        assertThat(r.json().at("/sesion/roles/0").asText()).isEqualTo("ABOGADO");
        assertThat(r.json().at("/sesion/bufete/id").asText()).isEqualTo(c.bufeteId().toString());
        assertThat(r.json().at("/sesion/permisos/PREPARAR_BORRADOR").asText()).isEqualTo("P");
        assertThat(r.json().at("/sesion/permisos").has("GESTIONAR_EQUIPO")).isFalse();
        assertThat(cliente.cookie("TM_SESION")).isNotBlank();

        Resp sesion = cliente.get("/api/v1/auth/sesion");
        assertThat(sesion.status()).isEqualTo(200);
        assertThat(sesion.json().path("usuarioId").asText()).isEqualTo(c.id().toString());
        assertThat(sesion.json().path("inactividadSegundos").asLong()).isEqualTo(900);
        assertThat(sesion.json().path("absolutaEn").asText()).isNotBlank();
    }

    @Test
    void emailNoDistingueMayusculas() {
        Cuenta c = abogado();
        assertThat(cliente().login("  " + c.email().toUpperCase() + " ", c.clave()).status()).isEqualTo(200);
    }

    @Test
    void cuentaInexistenteYClaveIncorrectaRespondenIdentico() {
        Cuenta c = abogado();
        Resp malaClave = cliente().login(c.email(), "otra-clave-que-no-es-1");
        Resp inexistente = cliente().login("nadie-" + UUID.randomUUID() + "@prueba.invalid", "otra-clave-que-no-es-1");
        assertThat(malaClave.status()).isEqualTo(401).isEqualTo(inexistente.status());
        assertThat(malaClave.codigo()).isEqualTo("CREDENCIALES_INVALIDAS").isEqualTo(inexistente.codigo());
        assertThat(malaClave.json().path("detail").asText()).isEqualTo(inexistente.json().path("detail").asText());
        assertThat(malaClave.json().path("title").asText()).isEqualTo(inexistente.json().path("title").asText());
        assertThat(malaClave.json().path("type").asText()).isEqualTo(inexistente.json().path("type").asText());
        assertThat(malaClave.body()).doesNotContain(c.email());
    }

    @Test
    void cincoFallosBloqueanTemporalmenteYLaRespuestaEsLaMismaParaCuentasInexistentes() {
        Cuenta c = abogado();
        String inexistente = "fantasma-" + UUID.randomUUID() + "@prueba.invalid";
        for (String correo : new String[] {c.email(), inexistente}) {
            ApiClient cliente = cliente();
            for (int i = 1; i <= 4; i++) {
                assertThat(cliente.login(correo, "clave-equivocada-" + i).status()).as("fallo %d de %s", i, correo)
                        .isEqualTo(401);
            }
            Resp quinto = cliente.login(correo, "clave-equivocada-5");
            assertThat(quinto.status()).as("el quinto fallo ya informa el bloqueo").isEqualTo(429);
            assertThat(quinto.codigo()).isEqualTo("INTENTOS_EXCEDIDOS");
            assertThat(Long.parseLong(quinto.cabecera("Retry-After"))).isBetween(1L, 900L);
            // Durante el bloqueo ni siquiera la clave correcta entra (y no revela si la cuenta existe).
            Resp conClaveBuena = cliente.login(correo, correo.equals(c.email()) ? c.clave() : "x".repeat(14));
            assertThat(conClaveBuena.status()).isEqualTo(429);
            assertThat(conClaveBuena.codigo()).isEqualTo("INTENTOS_EXCEDIDOS");
        }
    }

    @Test
    void loginExitosoReiniciaElContadorDeFallos() {
        Cuenta c = abogado();
        ApiClient cliente = cliente();
        for (int i = 0; i < 3; i++) {
            assertThat(cliente.login(c.email(), "mal-" + i).status()).isEqualTo(401);
        }
        assertThat(cliente.login(c.email(), c.clave()).status()).isEqualTo(200);
        for (int i = 0; i < 3; i++) {
            assertThat(cliente().login(c.email(), "mal-" + i).status()).as("sigue siendo 401").isEqualTo(401);
        }
    }

    @Test
    void intentosNoGuardanElCorreoNiLaClaveSoloHuellaEIp() {
        Cuenta c = abogado();
        cliente().login(c.email(), "una-clave-secreta-incorrecta");
        long total = Escenario.contar("select count(*) from portal.intento_login");
        assertThat(total).isPositive();
        assertThat(Escenario.contar("select count(*) from portal.intento_login where octet_length(email_hash) <> 32")).isZero();
        assertThat(Escenario.contar("select count(*) from portal.intento_login where host(ip) = '127.0.0.1' or host(ip) = '::1'"))
                .isPositive();
        // La huella es HMAC: no coincide con el SHA-256 simple del correo.
        assertThat(Escenario.contar("select count(*) from portal.intento_login where email_hash = digest(?, 'sha256')",
                c.email())).isZero();
    }

    @Test
    void cuentaDesactivadaNoEntraConRespuestaGenerica() {
        Cuenta c = abogado();
        Escenario.ejecutar("update portal.miembro set activo = false where usuario_id = ?", c.id());
        // El bufete conserva un admin activo para respetar la regla del ultimo administrador (no aplica a un abogado).
        Resp r = cliente().login(c.email(), c.clave());
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.codigo()).isEqualTo("CREDENCIALES_INVALIDAS");
    }

    @Test
    void bufeteInactivoImpideElIngreso() {
        Cuenta c = abogado();
        Escenario.ejecutar("update portal.bufete set activo = false where bufete_id = ?", c.bufeteId());
        assertThat(cliente().login(c.email(), c.clave()).status()).isEqualTo(401);
    }

    @Test
    void proveedorIniciaSesionSinBufete() {
        Cuenta p = escenario().crearProveedor("prov-login");
        Resp r = cliente().login(p.email(), p.clave());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json().at("/sesion/tipo").asText()).isEqualTo("PROVEEDOR");
        assertThat(r.json().at("/sesion").has("bufete")).isFalse();
        assertThat(r.json().at("/sesion/roles/0").asText()).isEqualTo("PROVEEDOR");
    }

    @Test
    void cuerpoInvalidoDa422ConCamposYNoRevelaNada() {
        Resp r = cliente().login("", "");
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.codigo()).isEqualTo("VALIDACION");
        assertThat(r.json().path("campos")).isNotEmpty();
        Resp malformado = cliente().enviar("POST", "/api/v1/auth/login", "{no es json", true, Map.of());
        assertThat(malformado.status()).isEqualTo(400);
        assertThat(malformado.codigo()).isEqualTo("CUERPO_INVALIDO");
    }

    @Test
    void recursosProtegidosSinSesionDan401ConProblemJson() {
        Resp r = cliente().get("/api/v1/equipo/miembros");
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.cabecera("Content-Type")).contains("application/problem+json");
        assertThat(r.codigo()).isEqualTo("NO_AUTENTICADO");
        assertThat(r.json().path("correlacion").asText()).isNotBlank();
    }
}
