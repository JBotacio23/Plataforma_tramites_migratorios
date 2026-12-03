package pa.tramites.portal.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;

/** Cliente HTTP de pruebas con jar de cookies propio (una instancia = un navegador) y manejo automatico de CSRF. */
public final class ApiClient {

    /** Respuesta HTTP simplificada. */
    public record Resp(int status, HttpHeaders headers, String body) {

        private static final ObjectMapper MAPPER = new ObjectMapper();

        public JsonNode json() {
            try {
                return MAPPER.readTree(body == null || body.isBlank() ? "{}" : body);
            } catch (IOException e) {
                throw new IllegalStateException("Cuerpo no JSON: " + body, e);
            }
        }

        public String codigo() {
            return json().path("codigo").asText(null);
        }

        public String cabecera(String nombre) {
            return headers.firstValue(nombre).orElse(null);
        }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    private final String base;
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
    private final HttpClient http = HttpClient.newBuilder()
            .cookieHandler(cookies)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public ApiClient(int puerto) {
        this.base = "http://localhost:" + puerto;
    }

    public String base() {
        return base;
    }

    public Resp get(String ruta) {
        return enviar("GET", ruta, null, true, Map.of());
    }

    public Resp post(String ruta, Object cuerpo) {
        return enviar("POST", ruta, cuerpo, true, Map.of());
    }

    public Resp put(String ruta, Object cuerpo) {
        return enviar("PUT", ruta, cuerpo, true, Map.of());
    }

    public Resp patch(String ruta, Object cuerpo) {
        return enviar("PATCH", ruta, cuerpo, true, Map.of());
    }

    public Resp delete(String ruta) {
        return enviar("DELETE", ruta, null, true, Map.of());
    }

    /** Envia sin cabecera CSRF aunque haya cookie (para probar el rechazo). */
    public Resp postSinCsrf(String ruta, Object cuerpo) {
        return enviar("POST", ruta, cuerpo, false, Map.of());
    }

    public Resp enviar(String metodo, String ruta, Object cuerpo, boolean csrf, Map<String, String> cabeceras) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + ruta));
            b.header("Accept", "application/json");
            boolean escritura = !metodo.equals("GET") && !metodo.equals("HEAD");
            if (escritura && csrf) {
                if (cookie("XSRF-TOKEN") == null) {
                    enviar("GET", "/api/v1/auth/csrf", null, false, Map.of());
                }
                b.header("X-XSRF-TOKEN", cookie("XSRF-TOKEN"));
            }
            if (cuerpo != null) {
                b.setHeader("Content-Type", "application/json");
                b.method(metodo, HttpRequest.BodyPublishers.ofString(
                        cuerpo instanceof String s ? s : MAPPER.writeValueAsString(cuerpo)));
            } else {
                b.method(metodo, HttpRequest.BodyPublishers.noBody());
            }
            cabeceras.forEach(b::setHeader);
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            return new Resp(r.statusCode(), r.headers(), r.body());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Respuesta binaria (descargas). */
    public record Binario(int status, HttpHeaders headers, byte[] cuerpo) {

        public String cabecera(String nombre) {
            return headers.firstValue(nombre).orElse(null);
        }

        public String texto() {
            return new String(cuerpo, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    /** GET que devuelve los bytes sin interpretarlos. */
    public Binario getBinario(String ruta) {
        try {
            HttpRequest r = HttpRequest.newBuilder(URI.create(base + ruta)).header("Accept", "*/*").GET().build();
            HttpResponse<byte[]> resp = http.send(r, HttpResponse.BodyHandlers.ofByteArray());
            return new Binario(resp.statusCode(), resp.headers(), resp.body());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** POST multipart/form-data con campos de texto y un archivo (parte {@code parte}). */
    public Resp multipart(String metodo, String ruta, Map<String, String> campos, String parte, String nombreArchivo,
                          byte[] contenido) {
        try {
            if (cookie("XSRF-TOKEN") == null) {
                enviar("GET", "/api/v1/auth/csrf", null, false, Map.of());
            }
            String frontera = "----tm" + System.nanoTime();
            java.io.ByteArrayOutputStream cuerpo = new java.io.ByteArrayOutputStream();
            for (Map.Entry<String, String> c : campos.entrySet()) {
                escribir(cuerpo, "--" + frontera + CRLF + "Content-Disposition: form-data; name=\"" + c.getKey() + "\""
                        + CRLF + CRLF + c.getValue() + CRLF);
            }
            if (contenido != null) {
                escribir(cuerpo, "--" + frontera + CRLF + "Content-Disposition: form-data; name=\"" + parte
                        + "\"; filename=\"" + nombreArchivo + "\"" + CRLF + "Content-Type: application/octet-stream"
                        + CRLF + CRLF);
                cuerpo.write(contenido);
                escribir(cuerpo, CRLF);
            }
            escribir(cuerpo, "--" + frontera + "--" + CRLF);
            HttpRequest r = HttpRequest.newBuilder(URI.create(base + ruta))
                    .header("Accept", "application/json")
                    .header("X-XSRF-TOKEN", cookie("XSRF-TOKEN"))
                    .header("Content-Type", "multipart/form-data; boundary=" + frontera)
                    .method(metodo, HttpRequest.BodyPublishers.ofByteArray(cuerpo.toByteArray()))
                    .build();
            HttpResponse<String> resp = http.send(r, HttpResponse.BodyHandlers.ofString());
            return new Resp(resp.statusCode(), resp.headers(), resp.body());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static final String CRLF = "\r\n";

    private static void escribir(java.io.ByteArrayOutputStream destino, String texto) throws IOException {
        destino.write(texto.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Sube un archivo en la parte {@code archivo} (POST). */
    public Resp subir(String ruta, String nombreArchivo, byte[] contenido) {
        return multipart("POST", ruta, Map.of(), "archivo", nombreArchivo, contenido);
    }

    /** Sube un archivo en la parte {@code archivo} con campos adicionales. */
    public Resp subir(String ruta, Map<String, String> campos, String nombreArchivo, byte[] contenido) {
        return multipart("POST", ruta, campos, "archivo", nombreArchivo, contenido);
    }

    /** Secretos TOTP de las cuentas de prueba (comparten base de datos entre clases). */
    private static final Map<String, String> SECRETOS_2FA = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Inicio de sesion COMPLETO, como un usuario real: clave y segundo factor (obligatorio). La primera vez activa el
     * factor; despues escribe el codigo. Si la clave falla devuelve esa respuesta. El cuerpo final trae {@code sesion}.
     */
    public Resp login(String email, String clave) {
        Resp primero = soloClave(email, clave);
        if (primero.status() != 200) {
            return primero;
        }
        String cuenta = email.trim().toLowerCase(java.util.Locale.ROOT);
        if (primero.json().path("enrolar").asBoolean()) {
            Resp qr = post("/api/v1/auth/2fa/enrolar", Map.of());
            if (qr.status() != 200) {
                return qr;
            }
            String secreto = qr.json().path("secreto").asText();
            SECRETOS_2FA.put(cuenta, secreto);
            return post("/api/v1/auth/2fa/activar", Map.of("codigo", codigoAhora(secreto)));
        }
        String secreto = SECRETOS_2FA.get(cuenta);
        if (secreto == null) {
            throw new IllegalStateException("Cuenta de prueba con 2FA activado fuera del ayudante: " + cuenta);
        }
        // Las pruebas entran varias veces en la misma ventana de 30 s: se libera el ultimo paso usado.
        Escenario.liberarPaso2fa(cuenta);
        return post("/api/v1/auth/2fa/verificar", Map.of("codigo", codigoAhora(secreto)));
    }

    public static String codigoAhora(String secreto) {
        return pa.tramites.portal.auth.dominio.Totp.codigo(secreto, java.time.Instant.now());
    }

    public static String secreto2fa(String email) {
        return SECRETOS_2FA.get(email.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /** Inicializa la cookie CSRF y hace solo el primer paso (POST /auth/login). */
    public Resp soloClave(String email, String clave) {
        enviar("GET", "/api/v1/auth/csrf", null, false, Map.of());
        Map<String, String> cuerpo = new LinkedHashMap<>();
        cuerpo.put("email", email);
        cuerpo.put("clave", clave);
        return post("/api/v1/auth/login", cuerpo);
    }

    public String cookie(String nombre) {
        return cookies.getCookieStore().getCookies().stream()
                .filter(c -> c.getName().equals(nombre)).map(HttpCookie::getValue).findFirst().orElse(null);
    }

    public void borrarCookies() {
        cookies.getCookieStore().removeAll();
    }

    public void ponerCookie(String nombre, String valor) {
        HttpCookie c = new HttpCookie(nombre, valor);
        c.setPath("/");
        cookies.getCookieStore().add(URI.create(base), c);
    }
}
