package pa.tramites.portal.testsupport;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.util.ContentCachingResponseWrapper;
import pa.tramites.portal.config.ContratoApi;

/**
 * HU-146: observa cada respuesta de error durante las pruebas y anota las que el contrato no declara (codigo ausente o
 * con otro estado HTTP). {@link ApiTestBase} hace fallar la prueba que las provoco.
 */
@TestConfiguration
public class VigilanteContrato {

    private static final Set<String> FUERA = ConcurrentHashMap.newKeySet();

    /** Devuelve y vacia las diferencias vistas. */
    static List<String> diferencias() {
        List<String> vistas = new ArrayList<>(FUERA);
        FUERA.clear();
        return vistas;
    }

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> filtroVigilanteContrato(ContratoApi contrato) {
        ObjectMapper json = new ObjectMapper();
        OncePerRequestFilter filtro = new OncePerRequestFilter() {
            @Override
            protected boolean shouldNotFilter(HttpServletRequest request) {
                return !request.getRequestURI().startsWith("/api/");
            }

            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws ServletException, IOException {
                ContentCachingResponseWrapper copia = new ContentCachingResponseWrapper(response);
                try {
                    chain.doFilter(request, copia);
                } finally {
                    if (copia.getStatus() >= 400
                            && request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod h
                            && contrato.conoce(h) && copia.getContentSize() > 0) {
                        String codigo = json.readTree(copia.getContentAsByteArray()).path("codigo").asText("");
                        Set<Integer> declarado = contrato.de(h).errores().getOrDefault(codigo, Set.of());
                        if (!codigo.isEmpty() && !declarado.contains(copia.getStatus())) {
                            FUERA.add(ContratoApi.clave(h) + " → " + copia.getStatus() + " " + codigo);
                        }
                    }
                    copia.copyBodyToResponse();
                }
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> registro = new FilterRegistrationBean<>(filtro);
        registro.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registro;
    }
}
