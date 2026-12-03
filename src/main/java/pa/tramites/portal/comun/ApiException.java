package pa.tramites.portal.comun;

import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * Error de negocio con codigo estable que {@link ProblemDetailAdvice} traduce a RFC 7807.
 * Nunca incluye SQL, trazas ni secretos en su mensaje.
 */
public class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final HttpStatus estado;
    private final String codigo;
    private final transient List<Campo> campos;
    private final Long reintentarEnSegundos;
    private final transient java.util.Map<String, Object> extras;

    /** Detalle por campo de un error de validacion. */
    public record Campo(String campo, String mensaje) { }

    public ApiException(HttpStatus estado, String codigo, String mensaje) {
        this(estado, codigo, mensaje, List.of(), null);
    }

    public ApiException(HttpStatus estado, String codigo, String mensaje, List<Campo> campos, Long reintentarEnSegundos) {
        super(mensaje);
        this.estado = estado;
        this.codigo = codigo;
        this.campos = List.copyOf(campos);
        this.reintentarEnSegundos = reintentarEnSegundos;
        this.extras = new java.util.LinkedHashMap<>();
    }

    public static ApiException conflictoRevision(int revisionVigente) {
        return conflicto("CONFLICTO_REVISION",
                "El registro fue modificado por otra persona. Recargue para ver la versión vigente.")
                .con("revisionVigente", revisionVigente);
    }

    public static ApiException noEncontrado() {
        return new ApiException(HttpStatus.NOT_FOUND, "NO_ENCONTRADO", "El recurso solicitado no existe o no está disponible.");
    }

    public static ApiException prohibido(String mensaje) {
        return new ApiException(HttpStatus.FORBIDDEN, "PROHIBIDO", mensaje);
    }

    public static ApiException conflicto(String codigo, String mensaje) {
        return new ApiException(HttpStatus.CONFLICT, codigo, mensaje);
    }

    public static ApiException invalido(String codigo, String mensaje) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, codigo, mensaje);
    }

    public static ApiException invalido(String codigo, String mensaje, List<Campo> campos) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, codigo, mensaje, campos, null);
    }

    public static ApiException solicitudInvalida(String codigo, String mensaje) {
        return new ApiException(HttpStatus.BAD_REQUEST, codigo, mensaje);
    }

    public static ApiException noAutenticado(String mensaje) {
        return new ApiException(HttpStatus.UNAUTHORIZED, "NO_AUTENTICADO", mensaje);
    }

    public static ApiException demasiadasSolicitudes(String codigo, String mensaje, long segundos) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, codigo, mensaje, List.of(), segundos);
    }

    public HttpStatus estado() {
        return estado;
    }

    public String codigo() {
        return codigo;
    }

    public List<Campo> campos() {
        return campos == null ? List.of() : campos;
    }

    /** Agrega una propiedad extra al cuerpo del problema (p. ej. revisionVigente). */
    public ApiException con(String clave, Object valor) {
        extras.put(clave, valor);
        return this;
    }

    public java.util.Map<String, Object> extras() {
        return extras == null ? java.util.Map.of() : extras;
    }

    public Long reintentarEnSegundos() {
        return reintentarEnSegundos;
    }
}
