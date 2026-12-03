package pa.tramites.portal.seguridad;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * El token CSRF de Spring Security es diferido: la cookie {@code XSRF-TOKEN} solo se escribe si alguien lo lee.
 * Este filtro lo materializa en cada respuesta para que el frontend (JS) siempre pueda leer la cookie y reenviarla en
 * la cabecera {@code X-XSRF-TOKEN}.
 */
public class CsrfCookieFilter extends OncePerRequestFilter {

    /**
     * Los archivos estaticos no materializan el token: una respuesta con {@code Set-Cookie} no se guarda en el CDN de
     * Vercel. El frontend obtiene la cookie con la pagina HTML o con {@code /api/v1/auth/csrf}.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String ruta = request.getRequestURI().substring(request.getContextPath().length());
        return ruta.startsWith("/assets/") || ruta.startsWith("/fonts/") || ruta.startsWith("/brand/")
                || ruta.matches(".*\\.(css|js|woff2?|png|jpe?g|webp|avif|svg|ico|webmanifest|txt)$");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        if (token != null) {
            token.getToken(); // fuerza la escritura de la cookie
        }
        chain.doFilter(request, response);
    }
}
