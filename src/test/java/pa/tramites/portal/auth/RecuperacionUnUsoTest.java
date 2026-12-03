package pa.tramites.portal.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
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

/** HU-123: recuperar acceso de cuenta con enlace de un solo uso y caducidad; respuestas genericas (HU-122). */
@Tag("HU-123")
@Tag("HU-122")
class RecuperacionUnUsoTest extends ApiTestBase {

    private static final String CLAVE_NUEVA = "Clave-Restablecida-2026";

    private UUID bufete() {
        return escenario().crearBufete("Bufete Recupera " + UUID.randomUUID());
    }

    private static String token(String url) {
        return url.substring(url.indexOf("token=") + 6);
    }

    private Resp enlaceDe(ApiClient admin, Cuenta objetivo) {
        Resp r = admin.post("/api/v1/equipo/miembros/" + objetivo.id() + "/enlace-recuperacion", null);
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        return r;
    }

    @Test
    void administradorGeneraEnlaceQueSeMuestraUnaVezYSoloSeGuardaSuHash() {
        UUID b = bufete();
        ApiClient admin = sesion(escenario().crearMiembro(b, "admin", Rol.ADMINISTRADOR));
        Cuenta abg = escenario().crearMiembro(b, "abg", Rol.ABOGADO);
        Resp r = enlaceDe(admin, abg);
        String url = r.json().path("url").asText();
        String token = token(url);
        assertThat(url).contains("/recuperar?token=");
        OffsetDateTime expira = OffsetDateTime.parse(r.json().path("expiraEn").asText());
        assertThat(expira).isBefore(OffsetDateTime.now().plusMinutes(31)).isAfter(OffsetDateTime.now().plusMinutes(20));

        assertThat(Escenario.contar("select count(*) from portal.recuperacion_token where token_hash = digest(?, 'sha256') "
                + "and sujeto_id = ? and generado_por is not null", token, abg.id())).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.recuperacion_token t where t::text like '%' || ? || '%'", token))
                .isZero();
        assertThat(Escenario.contar("select count(*) from portal.mensaje_saliente where bufete_id = ? and tipo = 'RECUPERACION' "
                + "and position(convert_to(?, 'UTF8') in enlace_cifrado) = 0", b, token)).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ? and accion = "
                + "'RECUPERACION_ENLACE_GENERADO' and detalle::text not like '%' || ? || '%'", b, token)).isEqualTo(1);
    }

    @Test
    void restablecerFijaLaClaveCierraSesionesYElTokenNoSeReutiliza() {
        UUID b = bufete();
        ApiClient admin = sesion(escenario().crearMiembro(b, "admin", Rol.ADMINISTRADOR));
        Cuenta abg = escenario().crearMiembro(b, "abg", Rol.ABOGADO);
        ApiClient sesionPrevia = sesion(abg);
        String token = token(enlaceDe(admin, abg).json().path("url").asText());

        ApiClient anonimo = cliente();
        Resp debil = anonimo.post("/api/v1/auth/recuperacion/restablecer", Map.of("token", token, "claveNueva", "corta"));
        assertThat(debil.status()).isEqualTo(422);
        assertThat(debil.codigo()).isEqualTo("CLAVE_DEBIL");

        Resp ok = anonimo.post("/api/v1/auth/recuperacion/restablecer", Map.of("token", token, "claveNueva", CLAVE_NUEVA));
        assertThat(ok.status()).as("la clave debil no consumio el token: " + ok.body()).isEqualTo(204);

        assertThat(sesionPrevia.get("/api/v1/auth/sesion").status()).as("sesiones previas cerradas").isEqualTo(401);
        assertThat(cliente().login(abg.email(), abg.clave()).status()).as("clave anterior").isEqualTo(401);
        assertThat(cliente().login(abg.email(), CLAVE_NUEVA).status()).isEqualTo(200);

        Resp repetido = anonimo.post("/api/v1/auth/recuperacion/restablecer",
                Map.of("token", token, "claveNueva", CLAVE_NUEVA + "-otra"));
        assertThat(repetido.status()).isEqualTo(400);
        assertThat(repetido.codigo()).isEqualTo("ENLACE_INVALIDO");
        assertThat(cliente().login(abg.email(), CLAVE_NUEVA + "-otra").status()).isEqualTo(401);
    }

    @Test
    void tokenVencidoOInexistenteRespondeIgual() {
        UUID b = bufete();
        ApiClient admin = sesion(escenario().crearMiembro(b, "admin", Rol.ADMINISTRADOR));
        Cuenta abg = escenario().crearMiembro(b, "abg", Rol.ABOGADO);
        String token = token(enlaceDe(admin, abg).json().path("url").asText());
        Escenario.ejecutar("update portal.recuperacion_token set expira_en = now() - interval '1 second' "
                + "where sujeto_id = ?", abg.id());

        ApiClient anonimo = cliente();
        Resp vencido = anonimo.post("/api/v1/auth/recuperacion/restablecer", Map.of("token", token, "claveNueva", CLAVE_NUEVA));
        Resp inexistente = anonimo.post("/api/v1/auth/recuperacion/restablecer",
                Map.of("token", "no-existe-" + UUID.randomUUID(), "claveNueva", CLAVE_NUEVA));
        assertThat(vencido.status()).isEqualTo(400).isEqualTo(inexistente.status());
        assertThat(vencido.codigo()).isEqualTo("ENLACE_INVALIDO").isEqualTo(inexistente.codigo());
        assertThat(vencido.json().path("detail").asText()).isEqualTo(inexistente.json().path("detail").asText());
        assertThat(cliente().login(abg.email(), CLAVE_NUEVA).status()).isEqualTo(401);
    }

    @Test
    void solicitudPublicaRespondeIgualExistaONoLaCuentaYSoloRegistraSiExiste() {
        UUID b = bufete();
        Cuenta abg = escenario().crearMiembro(b, "abg", Rol.ABOGADO);
        long antes = Escenario.contar("select count(*) from portal.recuperacion_token");
        ApiClient anonimo = cliente();

        Resp existente = anonimo.post("/api/v1/auth/recuperacion/solicitar", Map.of("email", abg.email()));
        long trasExistente = Escenario.contar("select count(*) from portal.recuperacion_token");
        Resp inexistente = anonimo.post("/api/v1/auth/recuperacion/solicitar",
                Map.of("email", "nadie-" + UUID.randomUUID() + "@prueba.invalid"));
        long trasInexistente = Escenario.contar("select count(*) from portal.recuperacion_token");

        assertThat(existente.status()).isEqualTo(202).isEqualTo(inexistente.status());
        assertThat(existente.body()).isEqualTo(inexistente.body());
        assertThat(trasExistente).isEqualTo(antes + 1);
        assertThat(trasInexistente).isEqualTo(trasExistente);
        assertThat(existente.body()).doesNotContain("token").doesNotContain("recuperar?");
        assertThat(Escenario.contar("select count(*) from portal.mensaje_saliente where bufete_id = ? and tipo = 'RECUPERACION'", b))
                .isEqualTo(1);
    }

    @Test
    void soloElAdministradorDelMismoBufetePuedeGenerarEnlaces() {
        UUID b = bufete();
        UUID otroBufete = bufete();
        Cuenta abg = escenario().crearMiembro(b, "abg", Rol.ABOGADO);
        ApiClient comoAbogado = sesion(escenario().crearMiembro(b, "abg2", Rol.ABOGADO));
        ApiClient adminAjeno = sesion(escenario().crearMiembro(otroBufete, "admin", Rol.ADMINISTRADOR));
        assertThat(comoAbogado.post("/api/v1/equipo/miembros/" + abg.id() + "/enlace-recuperacion", null).status()).isEqualTo(403);
        assertThat(adminAjeno.post("/api/v1/equipo/miembros/" + abg.id() + "/enlace-recuperacion", null).status()).isEqualTo(404);
        assertThat(Escenario.contar("select count(*) from portal.recuperacion_token where sujeto_id = ?", abg.id())).isZero();
    }

    @Test
    void cuentaDesactivadaNoPuedeRecuperarAcceso() {
        UUID b = bufete();
        Cuenta abg = escenario().crearMiembro(b, "abg", Rol.ABOGADO);
        Escenario.ejecutar("update portal.miembro set activo = false where usuario_id = ?", abg.id());
        cliente().post("/api/v1/auth/recuperacion/solicitar", Map.of("email", abg.email()));
        assertThat(Escenario.contar("select count(*) from portal.recuperacion_token where sujeto_id = ?", abg.id())).isZero();
    }
}
