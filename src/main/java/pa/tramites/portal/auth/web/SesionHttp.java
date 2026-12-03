package pa.tramites.portal.auth.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Component;
import pa.tramites.portal.auth.dominio.PendienteDosFactores;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Mecanica HTTP de la sesion: crea la sesion autenticada (con rotacion del id de sesion y del token CSRF para evitar
 * fijacion) y la destruye al cerrar sesion. No contiene reglas de negocio.
 */
@Component
public class SesionHttp {

    private final SecurityContextRepository contextoRepo;
    private final CsrfTokenRepository csrfRepo;

    private final int inactividadSegundos;

    public SesionHttp(SecurityContextRepository contextoRepo, CsrfTokenRepository csrfRepo,
                      @Value("${spring.session.timeout:15m}") Duration inactividad) {
        this.inactividadSegundos = Math.toIntExact(inactividad.toSeconds());
        this.contextoRepo = contextoRepo;
        this.csrfRepo = csrfRepo;
    }

    /** Vida corta del estado pendiente: 10 minutos para escanear el QR y escribir el codigo. */
    static final int SEGUNDOS_PENDIENTE = 600;

    /**
     * Clave correcta sin segundo factor: sesion NUEVA y SIN autenticar que solo guarda el estado pendiente.
     * Descarta cualquier sesion anterior (tambien una autenticada).
     */
    public void guardarPendiente(PendienteDosFactores pendiente, HttpServletRequest request,
                                 HttpServletResponse response) {
        cerrar(request);
        HttpSession sesion = request.getSession(true);
        sesion.setMaxInactiveInterval(SEGUNDOS_PENDIENTE);
        sesion.setAttribute(PendienteDosFactores.ATRIBUTO, pendiente);
        csrfRepo.saveToken(csrfRepo.generateToken(request), request, response);
    }

    /** Estado pendiente de la sesion actual, o {@code null}. */
    public PendienteDosFactores pendiente(HttpServletRequest request) {
        HttpSession sesion = request.getSession(false);
        return sesion != null && sesion.getAttribute(PendienteDosFactores.ATRIBUTO) instanceof PendienteDosFactores p
                ? p : null;
    }

    /** Abre la sesion autenticada. Solo debe llamarse tras superar el segundo factor. */
    public HttpSession iniciar(UsuarioSesion usuario, HttpServletRequest request, HttpServletResponse response) {
        List<GrantedAuthority> autoridades = usuario.roles().stream()
                .map(r -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r.name())).toList();
        SecurityContext contexto = SecurityContextHolder.createEmptyContext();
        contexto.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(usuario, null, autoridades));
        SecurityContextHolder.setContext(contexto);
        if (request.getSession(false) != null) {
            request.changeSessionId(); // anti fijacion de sesion
        } else {
            request.getSession(true);
        }
        HttpSession abierta = request.getSession(false);
        abierta.removeAttribute(PendienteDosFactores.ATRIBUTO);
        abierta.setMaxInactiveInterval(inactividadSegundos);
        contextoRepo.saveContext(contexto, request, response);
        csrfRepo.saveToken(csrfRepo.generateToken(request), request, response); // rota el token CSRF
        return request.getSession(false);
    }

    public void cerrar(HttpServletRequest request) {
        SecurityContextHolder.clearContext();
        HttpSession sesion = request.getSession(false);
        if (sesion != null) {
            sesion.invalidate();
        }
    }
}
