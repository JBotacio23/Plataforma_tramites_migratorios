package pa.tramites.portal.equipo.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.equipo.app.InvitacionService;

/** EQP-07 y EQP-08: rutas publicas de la invitacion (el token del enlace es la unica credencial). */
@RestController
@RequestMapping("/api/v1/invitaciones")
@Validated
@Tag(name = "Invitaciones")
public class InvitacionPublicaController {

    /** Datos para crear la cuenta. */
    public record AceptarRequest(@NotBlank @Size(max = 200) String nombreCompleto,
                                 @NotBlank @Size(max = 128) String clave) {
        @Override
        public String toString() {
            return "AceptarRequest[***]";
        }
    }

    private final InvitacionService invitaciones;

    public InvitacionPublicaController(InvitacionService invitaciones) {
        this.invitaciones = invitaciones;
    }

    @GetMapping("/{token}")
    @Operation(summary = "EQP-07 Muestra organización y rol a aceptar")
    public InvitacionService.Publica consultar(@PathVariable @Size(max = 200) String token) {
        return invitaciones.consultar(token);
    }

    @PostMapping("/{token}/aceptar")
    @Operation(summary = "EQP-08 Crea la cuenta aceptando organización y rol (un solo uso)")
    public ResponseEntity<Map<String, String>> aceptar(@PathVariable @Size(max = 200) String token,
                                                       @Valid @RequestBody AceptarRequest cuerpo) {
        invitaciones.aceptar(token, cuerpo.nombreCompleto(), cuerpo.clave());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("mensaje",
                "Cuenta creada. Ya puede iniciar sesión."));
    }
}
