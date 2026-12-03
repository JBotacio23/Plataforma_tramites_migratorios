package pa.tramites.portal.bufete.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.bufete.app.BufeteService;
import pa.tramites.portal.bufete.dominio.Bufete;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** EQP-01 y EQP-02: perfil del bufete. Solo el Administrador lo modifica. */
@RestController
@RequestMapping("/api/v1/bufete")
@Tag(name = "Bufete")
public class BufeteController {

    /** Perfil editable con control de concurrencia optimista ({@code revision}). */
    public record BufeteRequest(
            @NotBlank @Size(max = 200) String razonSocial,
            @Size(max = 200) String contactoNombre,
            @Email @Size(max = 254) String contactoEmail,
            @Size(max = 40) String contactoTelefono,
            @NotNull @Min(1) @Max(90) Integer umbralAlertaDias,
            @NotNull @Min(1) @Max(60) Integer plazoDerechosDiasHabiles,
            @NotNull Integer revision) { }

    private final BufeteService bufetes;
    private final AutorizacionRecurso autorizacion;

    public BufeteController(BufeteService bufetes, AutorizacionRecurso autorizacion) {
        this.bufetes = bufetes;
        this.autorizacion = autorizacion;
    }

    @GetMapping
    @Operation(summary = "EQP-01 Perfil de la organización")
    public Bufete obtener() {
        return bufetes.obtener(autorizacion.sesion());
    }

    @PutMapping
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EQP-02 Actualiza razón social y contacto (solo el administrador)")
    public Bufete actualizar(@Valid @RequestBody BufeteRequest cuerpo) {
        return bufetes.actualizar(autorizacion.sesion(),
                new BufeteService.Perfil(cuerpo.razonSocial(), cuerpo.contactoNombre(), cuerpo.contactoEmail(),
                        cuerpo.contactoTelefono(), cuerpo.umbralAlertaDias(), cuerpo.plazoDerechosDiasHabiles()),
                cuerpo.revision());
    }
}
