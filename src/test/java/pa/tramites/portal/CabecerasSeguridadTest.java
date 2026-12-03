package pa.tramites.portal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pa.tramites.portal.config.SecurityConfig;
import pa.tramites.portal.testsupport.PostgresTestSupport;

/** HU-124 (parcial F0): cabeceras de seguridad (CSP, nosniff, ...) y entrega del frontend compilado. */
@Tag("HU-124")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class CabecerasSeguridadTest {

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registry) {
        PostgresTestSupport.registrar(registry);
    }

    @Autowired
    TestRestTemplate http;

    @Test
    void landingDevuelve200ConCspYNosniff() {
        ResponseEntity<String> r = http.getForEntity("/", String.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(r.getBody()).contains("Trámites Migratorios");
        HttpHeaders h = r.getHeaders();
        assertThat(h.getFirst("Content-Security-Policy")).isEqualTo(SecurityConfig.CSP);
        assertThat(h.getFirst("Content-Security-Policy")).doesNotContain("unsafe-eval", "script-src 'unsafe-inline'");
        assertThat(h.getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(h.getFirst("Referrer-Policy")).isEqualTo("same-origin");
        assertThat(h.getFirst("Cross-Origin-Opener-Policy")).isEqualTo("same-origin");
        assertThat(h.getFirst("Permissions-Policy")).contains("camera=()");
        assertThat(h.getFirst("X-Frame-Options")).isEqualTo("DENY");
    }

    @Test
    void rutasLimpiasDeAccesoYShellDelPortal() {
        org.springframework.http.HttpHeaders conCookie = new org.springframework.http.HttpHeaders();
        conCookie.add(org.springframework.http.HttpHeaders.COOKIE, "TM_SESION=cualquiera");
        for (String ruta : new String[] {"/login", "/recuperar", "/invitacion", "/app", "/app/", "/app/clientes/123"}) {
            ResponseEntity<String> r = http.exchange(ruta, org.springframework.http.HttpMethod.GET,
                    new org.springframework.http.HttpEntity<>(conCookie), String.class);
            assertThat(r.getStatusCode()).as(ruta).isEqualTo(HttpStatus.OK);
            assertThat(r.getHeaders().getFirst("Content-Type")).as(ruta).startsWith("text/html");
            assertThat(r.getHeaders().getFirst("Content-Security-Policy")).as(ruta).isNotBlank();
        }
        assertThat(http.getForEntity("/app/inexistente.js", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void assetsConHashSeSirvenConCacheLargoInmutable() {
        String index = http.getForObject("/", String.class);
        assertThat(index).isNotNull();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(/assets/[^\"]+\\.js)").matcher(index);
        assertThat(m.find()).as("el index.html referencia un asset JS").isTrue();
        ResponseEntity<String> r = http.getForEntity(m.group(1), String.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(r.getHeaders().getCacheControl()).contains("max-age=31536000").contains("immutable")
                .as("s-maxage para que el CDN de Vercel lo guarde").contains("s-maxage=31536000");
        assertThat(r.getHeaders().get(org.springframework.http.HttpHeaders.SET_COOKIE))
                .as("un estatico con Set-Cookie no se guarda en el CDN").isNull();
    }

    @Test
    void fuentesSeSirvenConCacheLargoNoInmutable() {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(/fonts/[^\"')]+\\.woff2)")
                .matcher(http.getForObject("/", String.class) + cssDe("/"));
        if (!m.find()) {
            return; // build sin fuentes autoalojadas referenciadas: nada que comprobar
        }
        ResponseEntity<byte[]> r = http.getForEntity(m.group(1), byte[].class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(r.getHeaders().getCacheControl()).contains("max-age=2592000").contains("s-maxage")
                .doesNotContain("no-store").doesNotContain("immutable");
    }

    private String cssDe(String pagina) {
        StringBuilder css = new StringBuilder();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(/assets/[^\"]+\\.css)")
                .matcher(http.getForObject(pagina, String.class));
        while (m.find()) {
            css.append(http.getForObject(m.group(1), String.class));
        }
        return css.toString();
    }

    @Test
    void saludEsPublicaPeroApiSinAutenticacionDa401() {
        ResponseEntity<String> salud = http.getForEntity("/actuator/health", String.class);
        assertThat(salud.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(salud.getBody()).contains("UP");
        assertThat(http.getForEntity("/api/v1/clientes", String.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @org.springframework.boot.test.web.server.LocalServerPort
    int puerto;

    @Test
    void headSobreLaRaizEsPublicoComoGet() {
        var r = new pa.tramites.portal.testsupport.ApiClient(puerto).enviar("HEAD", "/", null, true, java.util.Map.of("Accept", "text/html"));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.cabecera("Content-Security-Policy")).isEqualTo(SecurityConfig.CSP);
        assertThat(r.cabecera("X-Content-Type-Options")).isEqualTo("nosniff");
    }
}
