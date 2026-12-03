package pa.tramites.portal.catalogo.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.catalogo.app.CatalogoProveedorService;
import pa.tramites.portal.catalogo.app.CatalogoService;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Cambio;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Version;
import pa.tramites.portal.catalogo.dominio.Edicion;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** CAT-07..11: consola del proveedor. Solo el rol Proveedor (URL + @PreAuthorize); publicar exige fuente/fecha/aprobador. */
@RestController
@RequestMapping("/api/v1/proveedor/catalogo")
@Validated
@Tag(name = "Catalogo del proveedor")
public class CatalogoProveedorController {

    /** Version a copiar al crear un borrador (por omision, la vigente de la modalidad). */
    public record NuevaVersionRequest(UUID copiarDeVersionId) { }

    /** Datos de publicacion (HU-057); su ausencia se rechaza con CATALOGO_FUENTE_REQUERIDA. */
    public record PublicarRequest(@Size(max = 400) String fuente, @Size(max = 500) String fuenteUrl,
                                  LocalDate fechaRevision, @Size(max = 200) String aprobador, Boolean aValidar) { }

    /** Motivo opcional del retiro. */
    public record RetirarRequest(@Size(max = 300) String motivo) { }

    private final CatalogoProveedorService proveedor;
    private final CatalogoService catalogo;
    private final AutorizacionRecurso autorizacion;

    public CatalogoProveedorController(CatalogoProveedorService proveedor, CatalogoService catalogo,
                                       AutorizacionRecurso autorizacion) {
        this.proveedor = proveedor;
        this.catalogo = catalogo;
        this.autorizacion = autorizacion;
    }

    @PostMapping("/modalidades/{id}/versiones")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.pleno('PUBLICAR_CATALOGO')")
    @Operation(summary = "CAT-07 Crea una version en BORRADOR_A_VALIDAR (copia la vigente)")
    public Version crear(@PathVariable short id, @RequestBody(required = false) NuevaVersionRequest cuerpo) {
        return proveedor.crearVersion(autorizacion.sesion(), id, cuerpo == null ? null : cuerpo.copiarDeVersionId());
    }

    @PutMapping("/versiones/{id}")
    @PreAuthorize("@perm.pleno('PUBLICAR_CATALOGO')")
    @Operation(summary = "CAT-08 Edita metadatos y/o reemplaza el contenido de una version no publicada")
    public Version editar(@PathVariable UUID id, @RequestBody Edicion cuerpo) {
        return proveedor.editar(autorizacion.sesion(), id, cuerpo);
    }

    @PostMapping("/versiones/{id}/publicar")
    @PreAuthorize("@perm.pleno('PUBLICAR_CATALOGO')")
    @Operation(summary = "CAT-09 Publica: exige fuente, fecha y aprobador; no altera expedientes existentes")
    public Version publicar(@PathVariable UUID id, @Valid @RequestBody PublicarRequest cuerpo) {
        return proveedor.publicar(autorizacion.sesion(), id, new CatalogoProveedorService.Publicacion(cuerpo.fuente(),
                cuerpo.fuenteUrl(), cuerpo.fechaRevision(), cuerpo.aprobador(), cuerpo.aValidar()));
    }

    @PostMapping("/versiones/{id}/retirar")
    @PreAuthorize("@perm.pleno('PUBLICAR_CATALOGO')")
    @Operation(summary = "CAT-10 Retira una version publicada")
    public Version retirar(@PathVariable UUID id, @RequestBody(required = false) RetirarRequest cuerpo) {
        return proveedor.retirar(autorizacion.sesion(), id, cuerpo == null ? null : cuerpo.motivo());
    }

    @GetMapping("/versiones/{id}/cambios")
    @PreAuthorize("@perm.pleno('PUBLICAR_CATALOGO')")
    @Operation(summary = "CAT-11 Historial de cambios: fuente, fecha, version y aprobador")
    public List<Cambio> cambios(@PathVariable UUID id) {
        return catalogo.cambios(id);
    }
}
