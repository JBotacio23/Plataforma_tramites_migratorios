package pa.tramites.portal.auth.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.auth.app.DosFactoresService;
import pa.tramites.portal.auth.app.SesionActualService;
import pa.tramites.portal.auth.dominio.PendienteDosFactores;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * AUT-09 a AUT-12 y AUT-17: segundo factor obligatorio. Las cuatro primeras operaciones funcionan solo con el estado
 * pendiente (clave ya verificada); las demas exigen sesion. Sin logica de negocio.
 */
@RestController
@RequestMapping("/api/v1/auth/2fa")
@Tag(name = "Segundo factor")
public class DosFactoresController {

    private static final String ATRIBUTO_CAMBIO = "pa.tramites.cambioDispositivo";

    /** Codigo de 6 digitos de la app o codigo de recuperacion. */
    public record CodigoRequest(@NotBlank @Size(max = 20) String codigo) {
        @Override
        public String toString() {
            return "CodigoRequest[***]";
        }
    }

    /** Reautenticacion para operaciones sensibles con sesion. */
    public record ReautenticacionRequest(@NotBlank @Size(max = 128) String clave,
                                         @NotBlank @Size(max = 6) String codigo) {
        @Override
        public String toString() {
            return "ReautenticacionRequest[***]";
        }
    }

    /** Datos para la app autenticadora: QR y, como alternativa, la clave escrita. */
    public record EnrolamientoResponse(String qr, String secreto, String uri) { }

    /** Sesion abierta; {@code codigos} solo viaja al activar y {@code codigosRestantes} al recuperar. */
    public record AccesoResponse(SesionActualService.Actual sesion, List<String> codigos, Integer codigosRestantes) { }

    /** Codigos de recuperacion nuevos (se muestran una sola vez). */
    public record CodigosResponse(List<String> codigos) { }

    private final DosFactoresService dosFactores;
    private final SesionActualService actual;
    private final SesionHttp sesionHttp;
    private final AutorizacionRecurso autorizacion;

    public DosFactoresController(DosFactoresService dosFactores, SesionActualService actual, SesionHttp sesionHttp,
                                 AutorizacionRecurso autorizacion) {
        this.dosFactores = dosFactores;
        this.actual = actual;
        this.sesionHttp = sesionHttp;
        this.autorizacion = autorizacion;
    }

    @PostMapping("/enrolar")
    @Operation(summary = "AUT-09 Genera el secreto y el QR (no activa nada)")
    public EnrolamientoResponse enrolar(HttpServletRequest request) {
        PendienteDosFactores p = pendiente(request);
        DosFactoresService.Enrolamiento e = dosFactores.enrolar(p);
        request.getSession(false).setAttribute(PendienteDosFactores.ATRIBUTO, p.conSecreto(e.secretoCifrado()));
        return respuesta(e);
    }

    @PostMapping("/activar")
    @Operation(summary = "AUT-10 Verifica el código, activa el factor, entrega 10 códigos de recuperación y abre sesión")
    public AccesoResponse activar(@Valid @RequestBody CodigoRequest cuerpo, HttpServletRequest request,
                                  HttpServletResponse response) {
        return abrir(dosFactores.activar(pendiente(request), cuerpo.codigo()), request, response);
    }

    @PostMapping("/verificar")
    @Operation(summary = "AUT-01b Segundo paso del inicio de sesión con el código de la app")
    public AccesoResponse verificar(@Valid @RequestBody CodigoRequest cuerpo, HttpServletRequest request,
                                    HttpServletResponse response) {
        return abrir(dosFactores.verificar(pendiente(request), cuerpo.codigo()), request, response);
    }

    @PostMapping("/recuperar")
    @Operation(summary = "AUT-11 Ingresa con un código de recuperación, que queda invalidado")
    public AccesoResponse recuperar(@Valid @RequestBody CodigoRequest cuerpo, HttpServletRequest request,
                                    HttpServletResponse response) {
        return abrir(dosFactores.recuperar(pendiente(request), cuerpo.codigo()), request, response);
    }

    @PostMapping("/cancelar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "AUT-01c Abandona el inicio de sesión pendiente")
    public void cancelar(HttpServletRequest request) {
        if (sesionHttp.pendiente(request) != null) {
            sesionHttp.cerrar(request);
        }
    }

    @PostMapping("/codigos")
    @Operation(summary = "AUT-12 Genera códigos de recuperación nuevos e invalida los anteriores")
    public CodigosResponse codigos(@Valid @RequestBody ReautenticacionRequest cuerpo) {
        return new CodigosResponse(dosFactores.regenerarCodigos(autorizacion.sesion(), cuerpo.clave(),
                cuerpo.codigo()));
    }

    @PostMapping("/dispositivo/enrolar")
    @Operation(summary = "AUT-17 Cambio de dispositivo (paso 1): pide clave y código actual, genera el QR nuevo")
    public EnrolamientoResponse prepararCambio(@Valid @RequestBody ReautenticacionRequest cuerpo,
                                               HttpServletRequest request) {
        DosFactoresService.Enrolamiento e = dosFactores.prepararCambioDispositivo(autorizacion.sesion(),
                cuerpo.clave(), cuerpo.codigo());
        request.getSession(false).setAttribute(ATRIBUTO_CAMBIO, e.secretoCifrado());
        return respuesta(e);
    }

    @PostMapping("/dispositivo/activar")
    @Operation(summary = "AUT-17 Cambio de dispositivo (paso 2): verifica el código nuevo y cierra las demás sesiones")
    public CodigosResponse confirmarCambio(@Valid @RequestBody CodigoRequest cuerpo, HttpServletRequest request) {
        UsuarioSesion usuario = autorizacion.sesion();
        HttpSession sesion = request.getSession(false);
        byte[] secreto = (byte[]) sesion.getAttribute(ATRIBUTO_CAMBIO);
        List<String> codigos = dosFactores.confirmarCambioDispositivo(usuario, secreto, cuerpo.codigo(),
                sesion.getId());
        sesion.removeAttribute(ATRIBUTO_CAMBIO);
        return new CodigosResponse(codigos);
    }

    private PendienteDosFactores pendiente(HttpServletRequest request) {
        PendienteDosFactores p = sesionHttp.pendiente(request);
        if (p == null) {
            throw ApiException.noAutenticado("La verificación caducó. Inicie sesión de nuevo.");
        }
        return p;
    }

    private AccesoResponse abrir(DosFactoresService.Acceso acceso, HttpServletRequest request,
                                 HttpServletResponse response) {
        HttpSession sesion = sesionHttp.iniciar(acceso.usuario(), request, response);
        return new AccesoResponse(
                actual.de(acceso.usuario(), sesion.getCreationTime(), sesion.getMaxInactiveInterval()),
                acceso.codigos().isEmpty() ? null : acceso.codigos(),
                acceso.codigosRestantes() < 0 ? null : acceso.codigosRestantes());
    }

    private static EnrolamientoResponse respuesta(DosFactoresService.Enrolamiento e) {
        return new EnrolamientoResponse(CodigoQr.comoDataUri(e.uri()), e.secreto(), e.uri());
    }
}
