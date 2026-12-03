package pa.tramites.portal.seguridad;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * HU-110: fija el contexto de bufete del hilo SOLO desde la sesion autenticada. Ignora por completo cualquier
 * {@code bufete_id} que envie el cliente (parametro, cuerpo o cabecera): este filtro no lee la peticion.
 */
public class ContextoBufeteFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean fijado = false;
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UsuarioSesion u) {
            ContextoSesion.establecer(new ContextoSesion.Contexto(u.bufeteId(), u.usuarioId(), u.rolContexto()));
            MDC.put("usuario", u.usuarioId().toString());
            fijado = true;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            if (fijado) {
                MDC.remove("usuario");
            }
            ContextoSesion.limpiar();
        }
    }
}
