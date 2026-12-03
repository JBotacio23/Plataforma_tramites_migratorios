package pa.tramites.portal.comun;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Pagina 404 del frontend ({@code static/404.html}) para rutas que NO son de la API cuando el cliente es un navegador.
 * Las rutas {@code /api/**} siguen respondiendo RFC 7807 (JSON). Si la pagina no esta en el classpath (build sin
 * frontend) se devuelve el JSON habitual.
 */
public final class PaginaNoEncontrada {

    private static final String RECURSO = "/static/404.html";

    private PaginaNoEncontrada() { }

    /** True si la peticion es un GET/HEAD de navegador (Accept: text/html) fuera de la API y de la documentacion. */
    public static boolean aplica(HttpServletRequest request) {
        String metodo = request.getMethod();
        if (!"GET".equals(metodo) && !"HEAD".equals(metodo)) {
            return false;
        }
        String ruta = request.getRequestURI();
        if (ruta.startsWith("/api/") || ruta.startsWith("/v3/") || ruta.startsWith("/actuator")) {
            return false;
        }
        String accept = request.getHeader("Accept");
        return accept != null && accept.contains("text/html");
    }

    /** Contenido de la pagina o vacio si no esta disponible. */
    public static Optional<byte[]> contenido() {
        try (InputStream in = PaginaNoEncontrada.class.getResourceAsStream(RECURSO)) {
            return in == null ? Optional.empty() : Optional.of(in.readAllBytes());
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** Escribe 404 + HTML; devuelve false si no hay pagina (el llamador responde JSON). */
    public static boolean escribir(HttpServletResponse response) throws IOException {
        Optional<byte[]> html = contenido();
        if (html.isEmpty() || response.isCommitted()) {
            return false;
        }
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        response.setContentType("text/html;charset=" + StandardCharsets.UTF_8.name());
        response.setHeader("Cache-Control", "no-store");
        response.getOutputStream().write(html.get());
        return true;
    }
}
