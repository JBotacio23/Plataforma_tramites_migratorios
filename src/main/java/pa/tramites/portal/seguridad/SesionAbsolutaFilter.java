package pa.tramites.portal.seguridad;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * HU-121: caducidad ABSOLUTA de la sesion (por defecto 8 h desde el login), ademas de la de inactividad (15 min) que
 * aplica Spring Session. Una sesion caducada se invalida y NO se reactiva: la peticion continua como anonima (401).
 */
public class SesionAbsolutaFilter extends OncePerRequestFilter {

    private final Duration maxima;
    private final Clock reloj;

    public SesionAbsolutaFilter(Duration maxima, Clock reloj) {
        this.maxima = maxima;
        this.reloj = reloj;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession sesion = request.getSession(false);
        if (sesion != null) {
            Instant creada = Instant.ofEpochMilli(sesion.getCreationTime());
            if (Duration.between(creada, reloj.instant()).compareTo(maxima) > 0) {
                SecurityContextHolder.clearContext();
                sesion.invalidate();
            }
        }
        chain.doFilter(request, response);
    }
}
