package pa.tramites.portal.auditoria.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.auditoria.app.AuditoriaRepositorio;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.EventoAuditoria;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.UsuarioSesion;

/** AUD-01..03: consulta de la bitacora de auditoria del bufete (solo lectura; ADM, AUD y PRV para eventos globales). */
@RestController
@RequestMapping("/api/v1/auditoria")
@Validated
@Tag(name = "Auditoría")
public class AuditoriaController {

    private final AuditoriaService servicio;
    private final AutorizacionRecurso autorizacion;

    public AuditoriaController(AuditoriaService servicio, AutorizacionRecurso autorizacion) {
        this.servicio = servicio;
        this.autorizacion = autorizacion;
    }

    @GetMapping
    @PreAuthorize("@perm.puede('CONSULTAR_AUDITORIA')")
    @Operation(summary = "AUD-01 Eventos con filtros (actor, objeto, acción, rango)")
    public Pagina<EventoAuditoria> listar(
            @RequestParam(required = false) UUID actor,
            @RequestParam(required = false) @Pattern(regexp = "^[A-Z_]{1,60}$") String accion,
            @RequestParam(required = false) @Pattern(regexp = "^[A-Za-z_]{1,60}$") String objetoTipo,
            @RequestParam(required = false) UUID objetoId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return servicio.listar(new AuditoriaRepositorio.Filtro(actor, accion, objetoTipo, objetoId, desde, hasta, false),
                page, size);
    }

    @GetMapping("/permisos")
    @PreAuthorize("@perm.puede('CONSULTAR_AUDITORIA')")
    @Operation(summary = "AUD-03 Cambios de permisos: actor, objetivo, momento (sin contraseñas)")
    public Pagina<EventoAuditoria> permisos(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return servicio.listar(new AuditoriaRepositorio.Filtro(null, null, null, null, desde, hasta, true), page, size);
    }

    @GetMapping("/verificar-cadena")
    @PreAuthorize("@perm.puede('CONSULTAR_AUDITORIA')")
    @Operation(summary = "AUD-02 Verifica el hash encadenado de la bitácora del bufete")
    public AuditoriaService.Verificacion verificarCadena() {
        UsuarioSesion u = autorizacion.sesion();
        return servicio.verificarCadena(u.bufeteId());
    }
}
