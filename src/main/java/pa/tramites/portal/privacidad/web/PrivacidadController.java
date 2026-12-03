package pa.tramites.portal.privacidad.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.comun.RevisionHttp;
import pa.tramites.portal.privacidad.app.PrivacidadService;
import pa.tramites.portal.privacidad.dominio.AccionRetencion;
import pa.tramites.portal.privacidad.dominio.EstadoSolicitud;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.PoliticaRetencion;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.ResultadoRetencion;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Solicitud;
import pa.tramites.portal.privacidad.dominio.TipoDato;
import pa.tramites.portal.privacidad.dominio.TipoSolicitud;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/**
 * PRI-01..06 (HU-N02 = HU-125, HU-126). Lectura: administrador y auditor (permiso PRIVACIDAD); escritura: solo el
 * administrador (nivel pleno).
 */
@RestController
@RequestMapping("/api/v1/privacidad")
@Tag(name = "Privacidad")
public class PrivacidadController {

    /** Un renglon de la politica de retencion. */
    public record PoliticaRequest(@NotNull TipoDato tipoDato, @NotNull AccionRetencion accion,
                                  @Min(1) @Max(600) Integer plazoMeses, @Size(max = 1000) String baseLegal,
                                  Boolean aValidar, Integer revision) { }

    /** PRI-02: politicas a guardar. */
    public record PoliticasRequest(@NotEmpty List<@Valid PoliticaRequest> politicas) { }

    /** PRI-03: simulacro (por defecto) o ejecucion. */
    public record EjecucionRequest(Boolean simulacro) { }

    /** PRI-04: alta de solicitud. */
    public record SolicitudRequest(UUID clienteId, @NotNull TipoSolicitud tipo,
                                   @NotBlank @Size(min = 3, max = 200) String solicitante,
                                   @NotBlank @Size(min = 5, max = 1000) String legitimacion,
                                   boolean legitimacionVerificada, LocalDate recibidaEn) { }

    /** PRI-06: respuesta. */
    public record RespuestaRequest(@NotNull EstadoSolicitud estado, @NotBlank @Size(max = 4000) String respuesta,
                                   Boolean legitimacionVerificada, Integer revision) { }

    /** Paso a tramite. */
    public record RevisionRequest(Integer revision) { }

    private final PrivacidadService servicio;
    private final AutorizacionRecurso autorizacion;

    public PrivacidadController(PrivacidadService servicio, AutorizacionRecurso autorizacion) {
        this.servicio = servicio;
        this.autorizacion = autorizacion;
    }

    // ===== HU-125 retencion =====

    @GetMapping("/retencion")
    @PreAuthorize("@perm.puede('PRIVACIDAD')")
    @Operation(summary = "PRI-01 Política de retención (un renglón por tipo de dato)")
    public PoliticaRetencion politica() {
        return servicio.politica(autorizacion.sesion());
    }

    @PutMapping("/retencion")
    @PreAuthorize("@perm.pleno('PRIVACIDAD')")
    @Operation(summary = "PRI-02 Define borrado / conservación legal / anonimización por tipo de dato")
    public PoliticaRetencion guardar(@Valid @RequestBody PoliticasRequest r) {
        return servicio.guardarPolitica(autorizacion.sesion(), r.politicas().stream()
                .map(p -> new PrivacidadService.CambioPolitica(p.tipoDato(), p.accion(), p.plazoMeses(), p.baseLegal(),
                        p.aValidar(), p.revision()))
                .toList());
    }

    @PostMapping("/retencion/ejecutar")
    @PreAuthorize("@perm.pleno('PRIVACIDAD')")
    @Operation(summary = "PRI-03 Simulacro o ejecución de la retención (solo conteos; nunca borra auditoría)")
    public ResultadoRetencion ejecutar(@RequestBody(required = false) EjecucionRequest r) {
        boolean simulacro = r == null || r.simulacro() == null || r.simulacro();
        return servicio.ejecutar(autorizacion.sesion(), simulacro);
    }

    // ===== HU-126 solicitudes =====

    @PostMapping("/solicitudes")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.pleno('PRIVACIDAD')")
    @Operation(summary = "PRI-04 Registra una solicitud de derechos; valida legitimación y calcula el plazo")
    public Solicitud registrar(@Valid @RequestBody SolicitudRequest r) {
        return servicio.registrarSolicitud(autorizacion.sesion(), new PrivacidadService.AltaSolicitud(r.clienteId(),
                r.tipo(), r.solicitante(), r.legitimacion(), r.legitimacionVerificada(), r.recibidaEn()));
    }

    @GetMapping("/solicitudes")
    @PreAuthorize("@perm.puede('PRIVACIDAD')")
    @Operation(summary = "PRI-05 Solicitudes y plazos (abiertas primero, por vencimiento)")
    public List<Solicitud> solicitudes(@RequestParam(required = false) EstadoSolicitud estado) {
        return servicio.solicitudes(autorizacion.sesion(), estado);
    }

    @GetMapping("/solicitudes/{id}")
    @PreAuthorize("@perm.puede('PRIVACIDAD')")
    @Operation(summary = "PRI-05 Detalle de una solicitud")
    public Solicitud solicitud(@PathVariable UUID id) {
        return servicio.obtenerSolicitud(autorizacion.sesion(), id);
    }

    @PostMapping("/solicitudes/{id}/tramite")
    @PreAuthorize("@perm.pleno('PRIVACIDAD')")
    @Operation(summary = "Marca una solicitud recibida como en trámite")
    public Solicitud enTramite(@PathVariable UUID id, @RequestBody(required = false) RevisionRequest r,
                               @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        int revision = RevisionHttp.resolver(ifMatch, r == null ? null : r.revision());
        return servicio.enTramite(autorizacion.sesion(), id, revision);
    }

    @PostMapping("/solicitudes/{id}/responder")
    @PreAuthorize("@perm.pleno('PRIVACIDAD')")
    @Operation(summary = "PRI-06 Responde (RESPONDIDA o RECHAZADA) con trazabilidad")
    public Solicitud responder(@PathVariable UUID id, @Valid @RequestBody RespuestaRequest r,
                               @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        int revision = RevisionHttp.resolver(ifMatch, r.revision());
        return servicio.responder(autorizacion.sesion(), id,
                new PrivacidadService.Respuesta(r.estado(), r.respuesta(), r.legitimacionVerificada()), revision);
    }
}
