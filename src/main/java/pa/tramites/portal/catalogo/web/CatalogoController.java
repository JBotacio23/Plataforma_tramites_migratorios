package pa.tramites.portal.catalogo.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.catalogo.app.CatalogoService;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.DetalleModalidad;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Formulario;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Modalidad;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Nacionalidad;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.TipoDocumento;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Version;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** CAT-01..06: lectura del catalogo de tramites para cualquier sesion (los borradores del proveedor no se ven). */
@RestController
@RequestMapping("/api/v1/catalogo")
@Tag(name = "Catalogo")
public class CatalogoController {

    private final CatalogoService catalogo;
    private final AutorizacionRecurso autorizacion;

    public CatalogoController(CatalogoService catalogo, AutorizacionRecurso autorizacion) {
        this.catalogo = catalogo;
        this.autorizacion = autorizacion;
    }

    @GetMapping("/modalidades")
    @Operation(summary = "CAT-01 Modalidades con alcance, esResidencia e insignias \"A validar\"/\"Ampliacion\"")
    public List<Modalidad> modalidades() {
        autorizacion.sesion();
        return catalogo.modalidades();
    }

    @GetMapping("/modalidades/{id}")
    @Operation(summary = "CAT-02 Requisitos de la modalidad con fuente oficial y fecha de revision")
    public DetalleModalidad detalle(@PathVariable short id) {
        autorizacion.sesion();
        return catalogo.detalle(id);
    }

    @GetMapping("/modalidades/{id}/versiones")
    @Operation(summary = "CAT-06 Versiones del catalogo de la modalidad (el expediente conserva la suya)")
    public List<Version> versiones(@PathVariable short id) {
        autorizacion.sesion();
        return catalogo.versiones(id);
    }

    @GetMapping("/formularios/{versionId}")
    @Operation(summary = "CAT-03 Esquema de una version: secciones, campos, condiciones y requisitos")
    public Formulario formulario(@PathVariable UUID versionId) {
        autorizacion.sesion();
        return catalogo.formulario(versionId);
    }

    @GetMapping("/nacionalidades")
    @Operation(summary = "CAT-04 Nacionalidades")
    public List<Nacionalidad> nacionalidades() {
        autorizacion.sesion();
        return catalogo.nacionalidades();
    }

    @GetMapping("/tipos-documento")
    @Operation(summary = "CAT-05 Tipos de documento y vigencias configuradas")
    public List<TipoDocumento> tiposDocumento() {
        autorizacion.sesion();
        return catalogo.tiposDocumento();
    }
}
