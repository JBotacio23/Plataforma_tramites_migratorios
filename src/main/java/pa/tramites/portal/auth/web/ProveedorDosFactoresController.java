package pa.tramites.portal.auth.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.auth.app.DosFactoresService;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** AUT-13 (proveedor): restablece el segundo factor del administrador de un bufete. */
@RestController
@RequestMapping("/api/v1/proveedor")
@Tag(name = "Segundo factor")
public class ProveedorDosFactoresController {

    /** Cuenta a restablecer y la validacion de identidad que lo justifica. */
    public record RestablecerRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 300) String motivo,
                                     @NotBlank @Size(max = 300) String evidencia) { }

    private final DosFactoresService dosFactores;
    private final AutorizacionRecurso autorizacion;

    public ProveedorDosFactoresController(DosFactoresService dosFactores, AutorizacionRecurso autorizacion) {
        this.dosFactores = dosFactores;
        this.autorizacion = autorizacion;
    }

    @PostMapping("/restablecer-2fa")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('PROVEEDOR')")
    @Operation(summary = "AUT-13 El proveedor restablece el segundo factor del administrador de un bufete")
    public void restablecer(@Valid @RequestBody RestablecerRequest cuerpo) {
        dosFactores.restablecerPorProveedor(autorizacion.sesion(), cuerpo.email(), cuerpo.motivo(), cuerpo.evidencia());
    }
}
