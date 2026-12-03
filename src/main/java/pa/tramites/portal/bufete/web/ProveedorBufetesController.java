package pa.tramites.portal.bufete.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.bufete.app.BufeteRepositorio;
import pa.tramites.portal.bufete.app.BufeteService;
import pa.tramites.portal.bufete.dominio.ModoBufete;
import pa.tramites.portal.bufete.dominio.TipoOrganizacion;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** LIC-09 y LIC-10: consola minima del proveedor para bufetes contratantes. */
@RestController
@RequestMapping("/api/v1/proveedor/bufetes")
@Tag(name = "Proveedor")
public class ProveedorBufetesController {

    /** Alta de un bufete contratante y correo de su administrador inicial. */
    public record AltaBufeteRequest(
            @NotBlank @Size(max = 200) String razonSocial,
            @Size(max = 200) String contactoNombre,
            @Email @Size(max = 254) String contactoEmail,
            @Size(max = 40) String contactoTelefono,
            @NotNull ModoBufete modo,
            @NotBlank @Email @Size(max = 254) String adminEmail,
            /** FIRMA si se omite. INDIVIDUAL: el administrador inicial es el propio abogado. */
            TipoOrganizacion tipoOrganizacion) { }

    private final BufeteService bufetes;
    private final AutorizacionRecurso autorizacion;

    public ProveedorBufetesController(BufeteService bufetes, AutorizacionRecurso autorizacion) {
        this.bufetes = bufetes;
        this.autorizacion = autorizacion;
    }

    @GetMapping
    @PreAuthorize("hasRole('PROVEEDOR')")
    @Operation(summary = "LIC-09 Lista mínima de bufetes")
    public List<BufeteRepositorio.Resumen> listar() {
        return bufetes.listarParaProveedor();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('PROVEEDOR')")
    @Operation(summary = "LIC-10 Alta del bufete contratante + administrador inicial (enlace de invitación)")
    public BufeteService.Alta crear(@Valid @RequestBody AltaBufeteRequest cuerpo) {
        return bufetes.crear(autorizacion.sesion(),
                new BufeteService.Perfil(cuerpo.razonSocial(), cuerpo.contactoNombre(), cuerpo.contactoEmail(),
                        cuerpo.contactoTelefono(), 7, 10),
                cuerpo.modo(), cuerpo.tipoOrganizacion() == null ? TipoOrganizacion.FIRMA : cuerpo.tipoOrganizacion(),
                cuerpo.adminEmail());
    }
}
