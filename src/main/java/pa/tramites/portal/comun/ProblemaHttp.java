package pa.tramites.portal.comun;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/**
 * Construye y escribe cuerpos RFC 7807 ({@code application/problem+json}) con la forma del plan 6.1:
 * {@code {type, title, status, detail, codigo, campos:[{campo, mensaje}], correlacion}}.
 * Compartido por {@link ProblemDetailAdvice} y por los filtros de seguridad (que no pasan por MVC).
 */
@Component
public class ProblemaHttp {

    private final ObjectMapper mapper;

    public ProblemaHttp(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** Cuerpo del problema; {@code detalle} es siempre un texto apto para el usuario (sin SQL, trazas ni secretos). */
    public static Map<String, Object> cuerpo(HttpStatus estado, String codigo, String detalle,
                                             List<ApiException.Campo> campos) {
        return cuerpo(estado, codigo, detalle, campos, Map.of());
    }

    public static Map<String, Object> cuerpo(HttpStatus estado, String codigo, String detalle,
                                             List<ApiException.Campo> campos, Map<String, Object> extras) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "urn:tramites:error:" + codigo.toLowerCase(java.util.Locale.ROOT).replace('_', '-'));
        m.put("title", titulo(estado));
        m.put("status", estado.value());
        m.put("detail", detalle);
        m.put("codigo", codigo);
        m.put("campos", campos == null ? List.of() : campos);
        java.util.UUID correlacion = ContextoPeticion.correlacion();
        m.put("correlacion", correlacion == null ? null : correlacion.toString());
        m.putAll(extras);
        return m;
    }

    static String titulo(HttpStatus estado) {
        return switch (estado) {
            case BAD_REQUEST -> "Solicitud inválida";
            case UNAUTHORIZED -> "No autenticado";
            case FORBIDDEN -> "Prohibido";
            case NOT_FOUND -> "No encontrado";
            case METHOD_NOT_ALLOWED -> "Método no permitido";
            case CONFLICT -> "Conflicto";
            case UNSUPPORTED_MEDIA_TYPE -> "Tipo de contenido no admitido";
            case UNPROCESSABLE_ENTITY -> "Datos no válidos";
            case TOO_MANY_REQUESTS -> "Demasiadas solicitudes";
            case PAYMENT_REQUIRED -> "Licencia requerida";
            case PAYLOAD_TOO_LARGE -> "Archivo demasiado grande";
            default -> "Error interno";
        };
    }

    /** Escribe la respuesta directamente (usado por filtros y manejadores de Spring Security). */
    public void escribir(HttpServletResponse response, HttpStatus estado, String codigo, String detalle,
                         Long reintentarEnSegundos) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(estado.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        if (reintentarEnSegundos != null) {
            response.setHeader("Retry-After", Long.toString(reintentarEnSegundos));
        }
        mapper.writeValue(response.getOutputStream(), cuerpo(estado, codigo, detalle, List.of()));
    }
}
