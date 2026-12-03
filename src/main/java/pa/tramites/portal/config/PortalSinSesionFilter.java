package pa.tramites.portal.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rendimiento: una pagina del portal (/app/**) pedida sin cookie de sesion se redirige al login desde el servidor.
 * Antes se descargaba el shell, se llamaba a la API, llegaba un 401 y recien entonces el navegador iba a /login
 * (Lighthouse lo medía en ~1,6 s). Con cookie (aunque haya caducado) se entrega el shell como siempre: la API sigue
 * siendo la que decide y el cliente redirige si responde 401. No cambia ninguna regla de acceso.
 */
@Component
public class PortalSinSesionFilter extends OncePerRequestFilter {

    private final String cookieSesion;

    public PortalSinSesionFilter(@Value("${server.servlet.session.cookie.name:TM_SESION}") String cookieSesion) {
        this.cookieSesion = cookieSesion;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String ruta = request.getRequestURI().substring(request.getContextPath().length());
        boolean paginaPortal = "/app".equals(ruta) || ruta.startsWith("/app/");
        boolean archivo = ruta.substring(ruta.lastIndexOf('/') + 1).contains(".");
        return !"GET".equals(request.getMethod()) || !paginaPortal || archivo;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain cadena)
            throws ServletException, IOException {
        Cookie[] cookies = request.getCookies();
        boolean conSesion = cookies != null && Arrays.stream(cookies).anyMatch(c -> cookieSesion.equals(c.getName()));
        if (conSesion) {
            cadena.doFilter(request, response);
            return;
        }
        String volver = request.getRequestURI().substring(request.getContextPath().length())
                + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
        // Location relativa (no sendRedirect): detras del proxy de Vercel el esquema interno es http y una URL
        // absoluta obligaria a un salto extra http -> https.
        response.setStatus(HttpServletResponse.SC_FOUND);
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Location",
                request.getContextPath() + "/login?volver=" + URLEncoder.encode(volver, StandardCharsets.UTF_8));
    }
}
