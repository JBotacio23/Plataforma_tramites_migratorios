package pa.tramites.portal.seguridad;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import pa.tramites.portal.comun.ProblemaHttp;

/**
 * HU-122: limite de tasa por IP (Bucket4j) en los endpoints publicos que reciben credenciales o tokens.
 * Responde 429 con {@code Retry-After}. No usa cabeceras reenviadas: la IP es la del socket.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Pattern RUTAS = Pattern.compile(
            "^/api/v1/(auth/login|auth/2fa/(enrolar|activar|verificar|recuperar)"
                    + "|auth/recuperacion/(solicitar|restablecer)|invitaciones/[^/]+/aceptar)$");
    private static final int MAX_CLAVES = 10_000;

    private final int porMinuto;
    private final ProblemaHttp problemas;
    private final Map<String, Bucket> cubos = new ConcurrentHashMap<>();

    public RateLimitFilter(int porMinuto, ProblemaHttp problemas) {
        this.porMinuto = porMinuto;
        this.problemas = problemas;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !RUTAS.matcher(request.getRequestURI()).matches();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (cubos.size() > MAX_CLAVES) {
            cubos.clear();
        }
        Bucket cubo = cubos.computeIfAbsent(request.getRemoteAddr(), ip -> Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(porMinuto).refillIntervally(porMinuto, Duration.ofMinutes(1)).build())
                .build());
        ConsumptionProbe sonda = cubo.tryConsumeAndReturnRemaining(1);
        if (sonda.isConsumed()) {
            chain.doFilter(request, response);
            return;
        }
        long segundos = Math.max(1, Duration.ofNanos(sonda.getNanosToWaitForRefill()).toSeconds());
        problemas.escribir(response, HttpStatus.TOO_MANY_REQUESTS, "LIMITE_EXCEDIDO",
                "Demasiadas solicitudes. Intente de nuevo en unos instantes.", segundos);
    }
}
