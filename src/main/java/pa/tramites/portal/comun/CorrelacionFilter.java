package pa.tramites.portal.comun;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Asigna un id de correlacion a cada peticion (MDC {@code correlacion}, cabecera {@code X-Correlacion}).
 * Siempre se genera en el servidor: no se acepta el valor del cliente (evita inyeccion en logs).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelacionFilter extends OncePerRequestFilter {

    public static final String MDC_CLAVE = "correlacion";
    public static final String CABECERA = "X-Correlacion";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        UUID correlacion = UUID.randomUUID();
        ContextoPeticion.establecer(new ContextoPeticion.Datos(correlacion, request.getRemoteAddr()));
        MDC.put(MDC_CLAVE, correlacion.toString());
        response.setHeader(CABECERA, correlacion.toString());
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_CLAVE);
            ContextoPeticion.limpiar();
        }
    }
}
