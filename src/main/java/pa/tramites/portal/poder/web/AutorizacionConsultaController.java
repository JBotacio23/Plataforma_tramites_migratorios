package pa.tramites.portal.poder.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.poder.app.AutorizacionConsultaService;
import pa.tramites.portal.poder.dominio.PoderVistas.Autorizacion;
import pa.tramites.portal.poder.dominio.PoderVistas.Aviso;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** POD-08..11: autorizacion de consulta a entidades y aviso de privacidad vigente. */
@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(name = "Autorizacion de consulta")
public class AutorizacionConsultaController {

    /** Autorizacion a registrar: finalidad + base + version del aviso mostrada + confirmacion; la evidencia es opcional. */
    public record AutorizacionRequest(@NotBlank @Size(max = 300) String finalidad,
                                      @NotBlank @Size(max = 500) String baseAplicable,
                                      @NotBlank @Size(max = 40) String avisoVersion, @NotNull Boolean confirmaAviso,
                                      @NotNull @Size(min = 1, max = 3) List<String> entidades, UUID evidenciaDocumentoId,
                                      LocalDate vigenteHasta) { }

    /** Revocacion con motivo. */
    public record RevocarAutorizacionRequest(@NotBlank @Size(max = 500) String motivo) { }

    private final AutorizacionConsultaService servicio;
    private final AutorizacionRecurso autorizacion;

    public AutorizacionConsultaController(AutorizacionConsultaService servicio, AutorizacionRecurso autorizacion) {
        this.servicio = servicio;
        this.autorizacion = autorizacion;
    }

    @PostMapping("/clientes/{id}/autorizaciones-consulta")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.puede('REGISTRAR_PODER')")
    @Operation(summary = "POD-08 Registra finalidad, base, version del aviso, evidencia opcional e IP real")
    public Autorizacion registrar(@PathVariable UUID id, @Valid @RequestBody AutorizacionRequest c) {
        return servicio.registrar(autorizacion.sesion(), id, new AutorizacionConsultaService.NuevaAutorizacion(
                c.finalidad(), c.baseAplicable(), c.avisoVersion(), Boolean.TRUE.equals(c.confirmaAviso()), c.entidades(),
                c.evidenciaDocumentoId(), c.vigenteHasta()));
    }

    @GetMapping("/clientes/{id}/autorizaciones-consulta")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "POD-09 Autorizaciones del cliente y su vigencia")
    public List<Autorizacion> deCliente(@PathVariable UUID id) {
        return servicio.deCliente(autorizacion.sesion(), id);
    }

    @PostMapping("/autorizaciones-consulta/{id}/revocar")
    @PreAuthorize("@perm.puede('REGISTRAR_PODER')")
    @Operation(summary = "POD-10 Revoca la autorizacion (las consultas posteriores quedan bloqueadas)")
    public Autorizacion revocar(@PathVariable UUID id, @Valid @RequestBody RevocarAutorizacionRequest c) {
        return servicio.revocar(autorizacion.sesion(), id, c.motivo());
    }

    @GetMapping("/privacidad/aviso-vigente")
    @Operation(summary = "POD-11 Texto, version y huella del aviso de privacidad vigente")
    public Aviso avisoVigente() {
        return servicio.avisoVigente();
    }
}
