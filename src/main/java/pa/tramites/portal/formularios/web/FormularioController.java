package pa.tramites.portal.formularios.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.comun.RevisionHttp;
import pa.tramites.portal.formularios.app.FormularioService;
import pa.tramites.portal.formularios.dominio.FormularioVistas.Faltante;
import pa.tramites.portal.formularios.dominio.FormularioVistas.FormularioVista;
import pa.tramites.portal.formularios.dominio.FormularioVistas.ValidacionVista;
import pa.tramites.portal.formularios.dominio.FormularioVistas.VersionResumen;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** FRM-01..05: formulario dinamico del expediente (esquema del catalogo, valores, faltantes y versiones). */
@RestController
@RequestMapping("/api/v1/expedientes/{id}")
@Validated
@Tag(name = "Formularios")
public class FormularioController {

    private static final String IF_MATCH = "If-Match";
    private static final int MAX_CAMPOS = 200;

    /** Borrador a guardar (PUT reemplaza TODO el conjunto de valores) o a validar; {@code revision} = de la version. */
    public record DatosRequest(@NotNull @Size(max = MAX_CAMPOS) Map<String, Object> datos, Integer revision) { }

    /** Valores a validar sin guardar. */
    public record ValidarRequest(@NotNull @Size(max = MAX_CAMPOS) Map<String, Object> datos) { }

    private final FormularioService formularios;
    private final AutorizacionRecurso autorizacion;

    public FormularioController(FormularioService formularios, AutorizacionRecurso autorizacion) {
        this.formularios = formularios;
        this.autorizacion = autorizacion;
    }

    @GetMapping("/formulario")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "FRM-01 Esquema del catalogo fijado + valores guardados + requisitos recalculados + faltantes")
    public FormularioVista ver(@PathVariable UUID id) {
        return formularios.ver(autorizacion.sesion(), id);
    }

    @PutMapping("/formulario")
    @PreAuthorize("@perm.puede('PREPARAR_BORRADOR')")
    @Operation(summary = "FRM-02 Guarda el borrador (incompleto permitido; valores invalidos = nada se guarda)")
    public FormularioVista guardar(@PathVariable UUID id, @Valid @RequestBody DatosRequest c,
                                   @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        return formularios.guardar(autorizacion.sesion(), id, c.datos(), RevisionHttp.resolver(ifMatch, c.revision()));
    }

    @PostMapping("/formulario/validar")
    @PreAuthorize("@perm.puede('PREPARAR_BORRADOR')")
    @Operation(summary = "FRM-03 Valida sin guardar: errores por campo y faltantes")
    public ValidacionVista validar(@PathVariable UUID id, @Valid @RequestBody ValidarRequest c) {
        return formularios.validar(autorizacion.sesion(), id, c.datos());
    }

    @GetMapping("/faltantes")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "FRM-04 Faltantes del borrador (campos y requisitos) con ancla")
    public List<Faltante> faltantes(@PathVariable UUID id) {
        return formularios.faltantes(autorizacion.sesion(), id);
    }

    @GetMapping("/versiones")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "FRM-05 Versiones del expediente y su origen de subsanacion")
    public List<VersionResumen> versiones(@PathVariable UUID id) {
        return formularios.versiones(autorizacion.sesion(), id);
    }
}
