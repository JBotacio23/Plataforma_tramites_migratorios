package pa.tramites.portal.comun;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * HU-135: traduce toda excepcion a RFC 7807 con {@code codigo} estable, {@code campos} y {@code correlacion}.
 * Nunca expone SQL, trazas, nombres de tablas ni secretos.
 */
@RestControllerAdvice
public class ProblemDetailAdvice {

    private static final Logger LOG = LoggerFactory.getLogger(ProblemDetailAdvice.class);
    private static final String SQLSTATE_FK = "23503";
    private static final String SQLSTATE_UNICO = "23505";
    private static final String SQLSTATE_CHECK = "23514";
    private static final String SQLSTATE_PRIVILEGIO = "42501";

    /** Reglas de negocio impuestas por triggers de BD: {codigo, estado HTTP, mensaje para el usuario}. */
    private static final String[][] REGLAS_BD = {
        {"PRACTICA_INDIVIDUAL_UN_ABOGADO", "422", "Una práctica individual admite un solo abogado principal. Para la revisión, invite a un colega con los roles ABOGADO y REVISOR."},
        {"PODER_REVISOR_NO_INDEPENDIENTE", "422", "El revisor del poder no puede ser el abogado representado ni quien lo registró."},
        {"PODER_TRANSICION_INVALIDA", "409", "El poder no admite ese cambio de estado."},
        {"PODER_SIN_DECISION", "409", "El cambio de estado del poder exige la decisión de un revisor independiente."},
        {"PODER_INMUTABLE", "409", "Los datos de un poder registrado no se modifican."},
        {"ABOGADO_PODER_INVALIDO", "422", "El poder se otorga a un abogado activo del bufete."},
        {"AUTORIZACION_INMUTABLE", "409", "Una autorización registrada solo se puede revocar."},
        {"DOCUMENTO_INMUTABLE", "409", "El contenido de un documento no se modifica."},
        {"DOCUMENTO_ESTADO_INVALIDO", "409", "El documento no admite ese cambio de estado de seguridad."},
        {"DOCUMENTO_EN_USO", "409", "El tipo del documento no cambia mientras esté adjunto a un requisito."},
        {"DOCUMENTO_OTRO_CLIENTE", "422", "El documento pertenece a otro cliente."},
        {"DOCUMENTO_NO_DISPONIBLE", "409", "El documento no está disponible (en cuarentena o rechazado)."},
        {"DOCUMENTO_INCOHERENTE", "422", "El soporte debe ser un documento del mismo cliente y del tipo indicado."},
        {"ADJUNTO_INCOHERENTE", "422", "El adjunto no corresponde al requisito indicado."},
        {"ADJUNTO_INMUTABLE", "409", "El vínculo de un adjunto no se modifica."},
        {"ADJUNTO_TRANSICION_INVALIDA", "409", "El adjunto no admite ese cambio de estado."},
        {"RETIRO_VERSION_REMITIDA", "409", "No se retira un adjunto de una versión ya remitida."},
        {"TITULAR_INVALIDO", "422", "El titular debe ser un abogado activo con idoneidad vigente."},
        {"RESPONSABLE_INVALIDO", "422", "El responsable debe ser un abogado activo del bufete."},
        {"REVISOR_INVALIDO", "422", "El revisor debe ser un integrante activo con rol Revisor."},
        {"REVISOR_NO_INDEPENDIENTE", "422", "El revisor no puede ser el responsable ni haber preparado el caso."},
        {"DELEGACION_INVALIDA", "422", "La delegación no es válida para este cliente o caso."},
        {"ASIGNACION_SIN_MOTIVO", "422", "Todo cambio de asignación exige un motivo."},
        {"PASAPORTE_INVALIDO", "422", "El pasaporte debe tener al menos 4 caracteres alfanuméricos."},
        {"CATALOGO_INMUTABLE", "409", "Una versión publicada o retirada del catálogo no se modifica; cree una versión nueva."},
        {"VERSION_INMUTABLE", "409", "Una versión que no es borrador no modifica sus datos."},
        {"AUTOAPROBACION_PROHIBIDA", "403", "El revisor no puede ser el responsable del caso ni haberlo preparado."},
        {"ACTUACION_NO_RESPONSABLE", "403", "Solo el abogado responsable del caso registra actuaciones."},
        {"PODER_NO_VIGENTE", "403", "No hay un poder aprobado y vigente que habilite esta actuación."},
        {"REVISOR_NO_ASIGNADO", "409", "Solo decide el revisor asignado al caso."},
        {"VERSION_NO_REMITIDA", "409", "Solo se decide sobre una versión remitida a revisión."},
        {"DECISION_INCOHERENTE", "422", "La decisión no corresponde a la versión del caso."},
        {"SEGUIMIENTO_TRANSICION_INVALIDA", "409", "La actuación no es válida para el seguimiento actual del caso."},
        {"FECHA_FUERA_DE_ORDEN", "409", "La actuación es anterior a la última registrada: la cronología no retrocede."},
        {"FECHA_FUTURA", "422", "Una actuación no puede estar fechada en el futuro."},
        {"EXPEDIENTE_CERRADO", "409", "El expediente está cerrado y no admite más actuaciones."},
        {"ACTUACION_INCOHERENTE", "422", "La actuación no corresponde al caso, su versión o su poder."},
        {"CONSULTA_INCOHERENTE", "422", "La comprobación no corresponde a ese requisito y versión."},
        {"CONSULTA_INMUTABLE", "409", "Una comprobación registrada no modifica su identidad ni sus parámetros."},
        {"CONSULTA_TRANSICION_INVALIDA", "409", "La comprobación no admite ese cambio de estado."},
        {"SIN_AUTORIZACION_CONSULTA", "409", "No hay una autorización de consulta vigente del cliente para la entidad."},
    };

    private final ObjectProvider<AuditoriaService> auditoria;

    public ProblemDetailAdvice(ObjectProvider<AuditoriaService> auditoria) {
        this.auditoria = auditoria;
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, Object>> api(ApiException e) {
        ResponseEntity.BodyBuilder b = ResponseEntity.status(e.estado()).contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (e.reintentarEnSegundos() != null) {
            b.header(HttpHeaders.RETRY_AFTER, Long.toString(e.reintentarEnSegundos()));
        }
        return b.body(ProblemaHttp.cuerpo(e.estado(), e.codigo(), e.getMessage(), e.campos(), e.extras()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, Object>> validacion(MethodArgumentNotValidException e) {
        List<ApiException.Campo> campos = e.getBindingResult().getFieldErrors().stream()
                .map(f -> new ApiException.Campo(f.getField(), f.getDefaultMessage()))
                .toList();
        return respuesta(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDACION", "Revise los campos indicados.", campos, null);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<Map<String, Object>> restricciones(ConstraintViolationException e) {
        List<ApiException.Campo> campos = e.getConstraintViolations().stream()
                .map(v -> new ApiException.Campo(v.getPropertyPath().toString(), v.getMessage()))
                .toList();
        return respuesta(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDACION", "Revise los campos indicados.", campos, null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, Object>> cuerpoIlegible() {
        return respuesta(HttpStatus.BAD_REQUEST, "CUERPO_INVALIDO", "El cuerpo de la solicitud no es un JSON válido.",
                List.of(), null);
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Map<String, Object>> parametro() {
        return respuesta(HttpStatus.BAD_REQUEST, "PARAMETRO_INVALIDO", "Un parámetro de la solicitud falta o no es válido.",
                List.of(), null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<Map<String, Object>> metodo() {
        return respuesta(HttpStatus.METHOD_NOT_ALLOWED, "METODO_NO_PERMITIDO", "Método HTTP no permitido para esta ruta.",
                List.of(), null);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Map<String, Object>> medio() {
        return respuesta(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "TIPO_NO_ADMITIDO", "Tipo de contenido no admitido.",
                List.of(), null);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Map<String, Object>> archivoGrande() {
        return respuesta(HttpStatus.PAYLOAD_TOO_LARGE, "ARCHIVO_DEMASIADO_GRANDE",
                "El archivo supera el tamaño máximo admitido.", List.of(), null);
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<Map<String, Object>> multipartInvalido() {
        return respuesta(HttpStatus.BAD_REQUEST, "MULTIPART_INVALIDO",
                "La solicitud multipart no es válida: envíe el archivo en el campo 'archivo'.", List.of(), null);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ResponseEntity<Map<String, Object>> parteFaltante() {
        return respuesta(HttpStatus.UNPROCESSABLE_ENTITY, "ARCHIVO_REQUERIDO", "Adjunte el archivo en el campo 'archivo'.",
                List.of(new ApiException.Campo("archivo", "Obligatorio")), null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Object> sinRecurso(HttpServletRequest request) {
        if (PaginaNoEncontrada.aplica(request)) {
            var html = PaginaNoEncontrada.contenido();
            if (html.isPresent()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.TEXT_HTML)
                        .header(HttpHeaders.CACHE_CONTROL, "no-store").body(html.get());
            }
        }
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(ProblemaHttp.cuerpo(HttpStatus.NOT_FOUND, "NO_ENCONTRADO",
                        "El recurso solicitado no existe o no está disponible.", List.of()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Map<String, Object>> denegado(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UsuarioSesion)) {
            return respuesta(HttpStatus.UNAUTHORIZED, "NO_AUTENTICADO", "Inicie sesión para continuar.", List.of(), null);
        }
        auditarDenegacion((UsuarioSesion) auth.getPrincipal(), request);
        return respuesta(HttpStatus.FORBIDDEN, "PROHIBIDO", "No tiene permiso para realizar esta operación.", List.of(), null);
    }

    @ExceptionHandler({AuthenticationException.class, AuthenticationCredentialsNotFoundException.class})
    ResponseEntity<Map<String, Object>> noAutenticado() {
        return respuesta(HttpStatus.UNAUTHORIZED, "NO_AUTENTICADO", "Inicie sesión para continuar.", List.of(), null);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> inesperado(Exception e) {
        Optional<ApiException> deBd = traducirBd(e);
        if (deBd.isPresent()) {
            return api(deBd.get());
        }
        LOG.error("Error no controlado (correlacion={})", ContextoPeticion.correlacion(), e);
        return respuesta(HttpStatus.INTERNAL_SERVER_ERROR, "ERROR_INTERNO",
                "Ocurrió un error inesperado. Indique el código de correlación al soporte.", List.of(), null);
    }

    /** Traduce violaciones de integridad de la BD a errores de negocio sin exponer SQL. */
    static Optional<ApiException> traducirBd(Throwable e) {
        SQLException sql = null;
        String mensajes = "";
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof SQLException s && sql == null) {
                sql = s;
            }
            mensajes = mensajes + " " + t.getMessage();
        }
        if (mensajes.contains("ULTIMO_ADMINISTRADOR")) {
            return Optional.of(ApiException.conflicto("ULTIMO_ADMINISTRADOR",
                    "El bufete debe conservar al menos un administrador activo."));
        }
        if (mensajes.contains("ROLES_INVALIDOS")) {
            return Optional.of(ApiException.invalido("ROLES_INVALIDOS",
                    "La combinación de roles no es válida (ASISTENTE y AUDITOR son exclusivos; REVISOR exige ABOGADO)."));
        }
        for (String[] regla : REGLAS_BD) {
            if (mensajes.contains(regla[0])) {
                return Optional.of(switch (regla[1]) {
                    case "409" -> ApiException.conflicto(regla[0], regla[2]);
                    case "403" -> new ApiException(HttpStatus.FORBIDDEN, regla[0], regla[2]);
                    default -> ApiException.invalido(regla[0], regla[2]);
                });
            }
        }
        if (sql == null) {
            return Optional.empty();
        }
        return switch (String.valueOf(sql.getSQLState())) {
            case SQLSTATE_FK -> Optional.of(ApiException.invalido("VINCULO_ENTRE_BUFETES",
                    "El vínculo solicitado no es válido para este bufete."));
            case SQLSTATE_UNICO -> Optional.of(ApiException.conflicto("DUPLICADO", "El registro ya existe."));
            case SQLSTATE_CHECK -> Optional.of(ApiException.invalido("DATOS_INVALIDOS",
                    "Los datos no cumplen las reglas de integridad."));
            case SQLSTATE_PRIVILEGIO -> Optional.of(ApiException.prohibido("No tiene permiso para esta operación."));
            default -> Optional.empty();
        };
    }

    private void auditarDenegacion(UsuarioSesion u, HttpServletRequest request) {
        try {
            AuditoriaService servicio = auditoria.getIfAvailable();
            if (servicio != null) {
                servicio.registrarDenegacion(u.bufeteId(), u.proveedor(), u.usuarioId(), request.getMethod(),
                        request.getRequestURI());
            }
        } catch (RuntimeException ex) {
            LOG.warn("No se pudo auditar el acceso denegado (correlacion={})", ContextoPeticion.correlacion());
        }
    }

    static ResponseEntity<Map<String, Object>> respuesta(HttpStatus estado, String codigo, String detalle,
                                                         List<ApiException.Campo> campos, Long reintentar) {
        ResponseEntity.BodyBuilder b = ResponseEntity.status(estado).contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (reintentar != null) {
            b.header(HttpHeaders.RETRY_AFTER, Long.toString(reintentar));
        }
        return b.body(ProblemaHttp.cuerpo(estado, codigo, detalle, campos));
    }
}
