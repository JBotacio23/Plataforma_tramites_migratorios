package pa.tramites.portal.seguridad;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.stereotype.Component;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auth.dominio.PendienteDosFactores;
import pa.tramites.portal.comun.PaginaNoEncontrada;
import pa.tramites.portal.comun.ProblemaHttp;

/** 401 / 403 de la cadena de filtros (fuera de MVC) en formato RFC 7807, con auditoria de accesos denegados. */
@Component
public class ManejadoresSeguridad implements AuthenticationEntryPoint, AccessDeniedHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ManejadoresSeguridad.class);

    private final ProblemaHttp problemas;
    private final AuditoriaService auditoria;

    public ManejadoresSeguridad(ProblemaHttp problemas, AuditoriaService auditoria) {
        this.problemas = problemas;
        this.auditoria = auditoria;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
            throws IOException {
        if (PaginaNoEncontrada.aplica(request) && PaginaNoEncontrada.escribir(response)) {
            return; // ruta de navegador desconocida o protegida: pagina 404 del frontend, sin revelar nada
        }
        HttpSession sesion = request.getSession(false);
        if (sesion != null && sesion.getAttribute(PendienteDosFactores.ATRIBUTO) instanceof PendienteDosFactores p) {
            problemas.escribir(response, HttpStatus.FORBIDDEN,
                    p.enrolar() ? "ENROLAMIENTO_2FA_REQUERIDO" : "SEGUNDO_FACTOR_REQUERIDO",
                    p.enrolar() ? "Debe activar el segundo factor antes de usar el portal."
                            : "Falta verificar el segundo factor.", null);
            return;
        }
        problemas.escribir(response, HttpStatus.UNAUTHORIZED, "NO_AUTENTICADO",
                "Su sesión no es válida o caducó. Inicie sesión de nuevo.", null);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
            throws IOException {
        if (ex instanceof CsrfException) {
            problemas.escribir(response, HttpStatus.FORBIDDEN, "CSRF_INVALIDO",
                    "La solicitud fue rechazada por seguridad. Recargue la página e intente de nuevo.", null);
            return;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UsuarioSesion u) {
            try {
                auditoria.registrarDenegacion(u.bufeteId(), u.proveedor(), u.usuarioId(), request.getMethod(),
                        request.getRequestURI());
            } catch (RuntimeException e) {
                LOG.warn("No se pudo auditar el acceso denegado");
            }
        }
        problemas.escribir(response, HttpStatus.FORBIDDEN, "PROHIBIDO",
                "No tiene permiso para realizar esta operación.", null);
    }
}
