package pa.tramites.portal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.config.SecurityConfig;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;

/**
 * GATE-F1 pendiente 4: el backend sirve las rutas limpias del frontend (mismo mapeo que frontend/vite.config.js) y
 * 404.html como pagina de error para rutas que no son de la API; la API sigue respondiendo RFC 7807.
 */
@Tag("HU-132")
@Tag("HU-135")
class RutasLimpiasTest extends ApiTestBase {

    private static final Map<String, String> HTML = Map.of("Accept", "text/html");

    private static String estatico(String nombre) throws IOException {
        try (InputStream in = RutasLimpiasTest.class.getResourceAsStream("/static/" + nombre)) {
            assertThat(in).as("static/" + nombre + " en el classpath").isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private Resp pagina(String ruta) {
        if (ruta.startsWith("/app")) {
            // El portal sin cookie de sesion redirige al login (PortalSinSesionFilter); aqui se prueba el shell.
            Map<String, String> h = new java.util.HashMap<>(HTML);
            h.put("Cookie", "TM_SESION=cualquiera");
            return cliente().enviar("GET", ruta, null, false, h);
        }
        return cliente().enviar("GET", ruta, null, false, HTML);
    }

    @Test
    void elPortalSinCookieDeSesionRedirigeAlLoginDesdeElServidor() {
        Resp r = cliente().enviar("GET", "/app/clientes/123?pestana=docs", null, false, HTML);
        assertThat(r.status()).isEqualTo(302);
        assertThat(r.cabecera("Location")).as("relativa: sin salto http -> https detras del proxy")
                .isEqualTo("/login?volver=%2Fapp%2Fclientes%2F123%3Fpestana%3Ddocs");
        assertThat(cliente().enviar("GET", "/app/inexistente.js", null, false, Map.of("Accept", "*/*")).status())
                .as("los archivos no se redirigen").isEqualTo(404);
    }

    @Test
    void cadaRutaLimpiaEntregaSuHtmlSinSesionYConLasCabecerasDeSeguridad() throws IOException {
        Map<String, String> rutas = new java.util.LinkedHashMap<>();
        rutas.put("/login", "login.html");
        rutas.put("/login/", "login.html");
        rutas.put("/recuperar", "recuperar.html");
        rutas.put("/recuperar/", "recuperar.html");
        rutas.put("/alcance", "alcance.html");
        rutas.put("/alcance/", "alcance.html");
        rutas.put("/invitacion", "invitacion.html");
        rutas.put("/invitacion/abc123token", "invitacion.html");
        rutas.put("/invitacion/abc123token/", "invitacion.html");
        rutas.put("/app", "app/index.html");
        rutas.put("/app/", "app/index.html");
        rutas.put("/app/clientes", "app/index.html");
        rutas.put("/app/clientes/0f8fad5b-d9cb-469f-a165-70867728950e", "app/index.html");
        rutas.put("/app/expedientes/algo/formulario", "app/index.html");
        rutas.put("/app/proveedor/catalogo", "app/index.html");
        for (Map.Entry<String, String> e : rutas.entrySet()) {
            Resp r = pagina(e.getKey());
            assertThat(r.status()).as(e.getKey()).isEqualTo(200);
            assertThat(r.cabecera("Content-Type")).as(e.getKey()).startsWith("text/html");
            assertThat(r.body()).as(e.getKey()).isEqualTo(estatico(e.getValue()));
            assertThat(r.cabecera("Content-Security-Policy")).as(e.getKey()).isEqualTo(SecurityConfig.CSP);
            assertThat(r.cabecera("X-Content-Type-Options")).isEqualTo("nosniff");
        }
    }

    @Test
    void losRecursosRaizQueUsanLasPaginasPublicasSeSirvenSinSesion() {
        for (String ruta : new String[] {"/boot.js", "/icons.svg", "/favicon.svg", "/favicon.ico", "/404.html", "/login.html",
            "/robots.txt", "/site.webmanifest"}) {
            assertThat(cliente().enviar("GET", ruta, null, false, Map.of("Accept", "*/*")).status()).as(ruta).isEqualTo(200);
        }
    }

    @Test
    void rutaDesconocidaDeNavegadorMuestraLa404DelFrontendConEstado404() throws IOException {
        String esperado = estatico("404.html");
        for (String ruta : new String[] {"/esta-ruta-no-existe", "/design-system", "/algo/mas/profundo", "/app/archivo-inexistente.html"}) {
            Resp anonimo = pagina(ruta);
            assertThat(anonimo.status()).as("anonimo " + ruta).isEqualTo(404);
            assertThat(anonimo.cabecera("Content-Type")).startsWith("text/html");
            assertThat(anonimo.body()).as(ruta).isEqualTo(esperado);
        }
        // Con sesion tambien (llega al manejador MVC en vez del punto de entrada de seguridad).
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Rutas");
        Resp conSesion = b.api1.enviar("GET", "/esta-ruta-no-existe", null, false, HTML);
        assertThat(conSesion.status()).isEqualTo(404);
        assertThat(conSesion.body()).isEqualTo(esperado);
        // HEAD tambien responde 404 (sin cuerpo).
        assertThat(cliente().enviar("HEAD", "/esta-ruta-no-existe", null, false, HTML).status()).isEqualTo(404);
    }

    @Test
    void laApiSiguePidiendoJsonProblemAunqueElClienteAcepteHtml() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Rutas Api");
        // Autenticado, ruta de API inexistente: RFC 7807, no HTML.
        Resp api = b.api1.enviar("GET", "/api/v1/no-existe", null, false, HTML);
        assertThat(api.status()).isEqualTo(404);
        assertThat(api.cabecera("Content-Type")).startsWith("application/problem+json");
        assertThat(api.codigo()).isEqualTo("NO_ENCONTRADO");
        // Sin sesion, la API responde 401 JSON (no la pagina 404) y no revela nada.
        ApiClient anonimo = cliente();
        Resp sinSesion = anonimo.enviar("GET", "/api/v1/clientes", null, false, HTML);
        assertThat(sinSesion.status()).isEqualTo(401);
        assertThat(sinSesion.cabecera("Content-Type")).startsWith("application/problem+json");
        // Cliente que pide JSON a una ruta desconocida autenticado: problema JSON.
        Resp json = b.api1.enviar("GET", "/esta-ruta-no-existe", null, false, Map.of("Accept", "application/json"));
        assertThat(json.status()).isEqualTo(404);
        assertThat(json.cabecera("Content-Type")).startsWith("application/problem+json");
        // Un archivo estatico inexistente no devuelve HTML disfrazado.
        Resp js = cliente().enviar("GET", "/app/inexistente.js", null, false, Map.of("Accept", "*/*"));
        assertThat(js.status()).isEqualTo(404);
        assertThat(js.cabecera("Content-Type")).doesNotStartWith("text/html");
    }
}
