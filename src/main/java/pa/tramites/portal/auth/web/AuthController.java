package pa.tramites.portal.auth.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.auth.app.AuthService;
import pa.tramites.portal.auth.app.RecuperacionService;
import pa.tramites.portal.auth.app.SesionActualService;
import pa.tramites.portal.auth.app.SesionesService;
import pa.tramites.portal.auth.dominio.PendienteDosFactores;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.UsuarioSesion;

/** AUT-01, 03, 04, 05, 06, 08, 14, 15, 16. Sin logica de negocio: delega en los servicios. */
@RestController
@RequestMapping("/api/v1/auth")
@Validated
@Tag(name = "Autenticación")
public class AuthController {

    /** Credenciales de acceso. */
    public record LoginRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 128) String clave) {
        @Override
        public String toString() {
            return "LoginRequest[***]";
        }
    }

    /**
     * Respuesta de login. El segundo factor es obligatorio: {@code requiere2fa} siempre es true y
     * {@code enrolar} indica si la cuenta debe activarlo antes. La sesion solo llega tras superarlo.
     */
    public record LoginResponse(boolean requiere2fa, boolean enrolar, SesionActualService.Actual sesion) { }

    /** Cambio de contrasena de la cuenta autenticada. */
    public record CambioClaveRequest(@NotBlank @Size(max = 128) String claveActual,
                                     @NotBlank @Size(max = 128) String claveNueva) {
        @Override
        public String toString() {
            return "CuerpoConClaves[***]";
        }
    }

    /** Solicitud de enlace de recuperacion. */
    public record SolicitudRecuperacionRequest(@NotBlank @Size(max = 254) String email) { }

    /** Aplicacion del token de recuperacion con la nueva clave. */
    public record RestablecerRequest(@NotBlank @Size(max = 200) String token,
                                     @NotBlank @Size(max = 128) String claveNueva) {
        @Override
        public String toString() {
            return "CuerpoConClaves[***]";
        }
    }

    private final AuthService auth;
    private final RecuperacionService recuperacion;
    private final SesionesService sesiones;
    private final SesionActualService actual;
    private final SesionHttp sesionHttp;
    private final AutorizacionRecurso autorizacion;

    private final Clock reloj;

    public AuthController(AuthService auth, RecuperacionService recuperacion, SesionesService sesiones,
                          SesionActualService actual, SesionHttp sesionHttp, AutorizacionRecurso autorizacion,
                          Clock reloj) {
        this.reloj = reloj;
        this.auth = auth;
        this.recuperacion = recuperacion;
        this.sesiones = sesiones;
        this.actual = actual;
        this.sesionHttp = sesionHttp;
        this.autorizacion = autorizacion;
    }

    @GetMapping("/csrf")
    @Operation(summary = "AUT-08 Inicializa la cookie XSRF-TOKEN y devuelve el nombre de cabecera")
    public Map<String, String> csrf(HttpServletRequest request) {
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        return Map.of("cabecera", token.getHeaderName(), "token", token.getToken());
    }

    @PostMapping("/login")
    @Operation(summary = "AUT-01 Inicia sesión (respuesta genérica; bloqueo temporal tras 5 fallos)")
    public LoginResponse login(@Valid @RequestBody LoginRequest cuerpo, HttpServletRequest request,
                               HttpServletResponse response) {
        AuthService.PrimerPaso paso = auth.login(cuerpo.email(), cuerpo.clave());
        sesionHttp.guardarPendiente(new PendienteDosFactores(paso.usuario(), paso.enrolar(), paso.huellaClave(), null,
                reloj.instant().plusSeconds(SesionHttp.SEGUNDOS_PENDIENTE).getEpochSecond()), request, response);
        return new LoginResponse(true, paso.enrolar(), null);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "AUT-03 Cierra la sesión en el servidor")
    public void logout(HttpServletRequest request) {
        auth.logout(autorizacion.sesion());
        sesionHttp.cerrar(request);
    }

    @GetMapping("/sesion")
    @Operation(summary = "AUT-04 Contexto de la sesión (usuario, bufete, roles, permisos); 401 si caducó")
    public SesionActualService.Actual sesion(HttpServletRequest request) {
        UsuarioSesion usuario = autorizacion.sesion();
        HttpSession sesion = request.getSession(false);
        return actual.de(usuario, sesion.getCreationTime(), sesion.getMaxInactiveInterval());
    }

    @GetMapping("/sesiones")
    @Operation(summary = "AUT-14 Sesiones activas de la cuenta")
    public List<SesionesService.SesionActiva> listarSesiones(HttpServletRequest request) {
        UsuarioSesion usuario = autorizacion.sesion();
        return sesiones.listar(usuario.usuarioId(), request.getSession(false).getId());
    }

    @DeleteMapping("/sesiones/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "AUT-15 Cierra otra sesión propia (id opaco)")
    public void cerrarSesion(@PathVariable @Pattern(regexp = "^[0-9a-f]{32}$") String id, HttpServletRequest request) {
        UsuarioSesion usuario = autorizacion.sesion();
        if (auth.cerrarSesion(usuario, id, request.getSession(false).getId())) {
            sesionHttp.cerrar(request);
        }
    }

    @PostMapping("/clave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "AUT-16 Cambia la contraseña (Argon2id); cierra las demás sesiones")
    public void cambiarClave(@Valid @RequestBody CambioClaveRequest cuerpo, HttpServletRequest request) {
        UsuarioSesion usuario = autorizacion.sesion();
        auth.cambiarClave(usuario, cuerpo.claveActual(), cuerpo.claveNueva(), request.getSession(false).getId());
    }

    @PostMapping("/recuperacion/solicitar")
    @Operation(summary = "AUT-05 Solicita recuperación; respuesta idéntica exista o no la cuenta")
    public ResponseEntity<Map<String, String>> solicitarRecuperacion(@Valid @RequestBody SolicitudRecuperacionRequest cuerpo) {
        recuperacion.solicitar(cuerpo.email());
        return ResponseEntity.accepted().body(Map.of("mensaje",
                "Si la cuenta existe, se registró la solicitud. Pida al administrador del bufete el enlace de recuperación."));
    }

    @PostMapping("/recuperacion/restablecer")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "AUT-06 Aplica el token de un solo uso y fija la nueva clave")
    public void restablecer(@Valid @RequestBody RestablecerRequest cuerpo) {
        recuperacion.restablecer(cuerpo.token(), cuerpo.claveNueva());
    }
}
