package pa.tramites.portal.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/** HU-121: sesion con caducidad por inactividad (15 min) y absoluta (8 h); una sesion caducada NO se reactiva. */
@Tag("HU-121")
class SesionCaducaTest extends ApiTestBase {

    private Cuenta abogado() {
        return escenario().crearMiembro(escenario().crearBufete("Bufete Sesion " + UUID.randomUUID()), "ses", Rol.ABOGADO);
    }

    @Test
    void laInactividadSeConfiguraEn15MinutosYCadaPeticionLaRenueva() {
        Cuenta c = abogado();
        ApiClient api = sesion(c);
        assertThat(api.get("/api/v1/auth/sesion").json().path("inactividadSegundos").asLong()).isEqualTo(Duration.ofMinutes(15).toSeconds());
        // La fila de sesion guarda el intervalo maximo de inactividad.
        assertThat(Escenario.contar("select count(*) from portal.spring_session where principal_name = ? and max_inactive_interval = 900",
                c.id().toString())).isEqualTo(1);
        long antes = (Long) Escenario.escalar("select expiry_time from portal.spring_session where principal_name = ?", c.id().toString());
        api.get("/api/v1/auth/sesion");
        long despues = (Long) Escenario.escalar("select expiry_time from portal.spring_session where principal_name = ?", c.id().toString());
        assertThat(despues).as("el uso renueva la ventana de inactividad").isGreaterThanOrEqualTo(antes);
    }

    @Test
    void sesionInactivaPorMasDe15MinutosCaduca401YNoSeReactiva() {
        Cuenta c = abogado();
        ApiClient api = sesion(c);
        assertThat(api.get("/api/v1/auth/sesion").status()).isEqualTo(200);
        // Simula 16 minutos sin actividad: la expiracion queda en el pasado.
        Escenario.ejecutar("update portal.spring_session set expiry_time = ?, last_access_time = ? where principal_name = ?",
                System.currentTimeMillis() - 1000, System.currentTimeMillis() - Duration.ofMinutes(16).toMillis(), c.id().toString());
        var r = api.get("/api/v1/auth/sesion");
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.codigo()).isEqualTo("NO_AUTENTICADO");
        // Reusar la misma cookie no la reactiva (la sesion ya no existe).
        assertThat(api.get("/api/v1/auth/sesion").status()).isEqualTo(401);
        assertThat(api.get("/api/v1/bufete").status()).isEqualTo(401);
        assertThat(Escenario.contar("select count(*) from portal.spring_session where principal_name = ?", c.id().toString()))
                .as("la sesion vencida no revive").isZero();
    }

    @Test
    void sesionConMasDe8HorasDeVidaCaducaAunqueHayaActividad() {
        Cuenta c = abogado();
        ApiClient api = sesion(c);
        long hace9Horas = System.currentTimeMillis() - Duration.ofHours(9).toMillis();
        Escenario.ejecutar("update portal.spring_session set creation_time = ? where principal_name = ?", hace9Horas,
                c.id().toString());
        assertThat(api.get("/api/v1/auth/sesion").status()).as("caducidad absoluta").isEqualTo(401);
        assertThat(api.get("/api/v1/auth/sesion").status()).isEqualTo(401);
        // Un login nuevo crea una sesion distinta y valida.
        assertThat(sesion(c).get("/api/v1/auth/sesion").status()).isEqualTo(200);
    }

    @Test
    void sesionDentroDeLosLimitesSigueVigente() {
        Cuenta c = abogado();
        ApiClient api = sesion(c);
        Escenario.ejecutar("update portal.spring_session set creation_time = ? where principal_name = ?",
                System.currentTimeMillis() - Duration.ofHours(7).toMillis(), c.id().toString());
        assertThat(api.get("/api/v1/auth/sesion").status()).isEqualTo(200);
    }

    @Test
    void cookieDeSesionEsHttpOnlySameSiteLaxYLaCsrfEsLegibleDesdeJs() {
        Cuenta c = abogado();
        ApiClient api = cliente();
        var login = api.login(c.email(), c.clave());
        var cookies = login.headers().allValues("Set-Cookie");
        String sesion = cookies.stream().filter(s -> s.startsWith("TM_SESION=")).findFirst().orElseThrow();
        assertThat(sesion).contains("HttpOnly").contains("SameSite=Lax").contains("Path=/");
        String xsrf = cookies.stream().filter(s -> s.startsWith("XSRF-TOKEN=")).findFirst().orElseThrow();
        assertThat(xsrf).doesNotContain("HttpOnly").contains("SameSite=Lax");
    }

    @Test
    void elIdDeSesionCambiaAlIniciarSesionAntiFijacion() {
        Cuenta c = abogado();
        ApiClient api = cliente();
        api.get("/api/v1/auth/csrf");
        api.ponerCookie("TM_SESION", "sesion-fijada-por-un-atacante");
        var login = api.login(c.email(), c.clave());
        assertThat(login.status()).isEqualTo(200);
        assertThat(login.headers().allValues("Set-Cookie")).anyMatch(h -> h.startsWith("TM_SESION=") && !h.contains("sesion-fijada"));
        assertThat(api.get("/api/v1/auth/sesion").status()).isEqualTo(200);
    }
}
