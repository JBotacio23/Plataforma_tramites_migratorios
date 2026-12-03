package pa.tramites.portal.privacidad.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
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
import pa.tramites.portal.privacidad.app.IncidenteService;
import pa.tramites.portal.privacidad.dominio.EstadoIncidente;
import pa.tramites.portal.privacidad.dominio.Impacto;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Incidente;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** PRI-07..09 (HU-128): incidentes de seguridad. Solo el administrador del bufete (permiso PRIVACIDAD pleno). */
@RestController
@RequestMapping("/api/v1/seguridad/incidentes")
@Tag(name = "Privacidad")
public class IncidenteController {

    /** Alta de incidente. Sin datos personales en ningun texto. */
    public record AltaRequest(@NotBlank @Size(min = 5, max = 150) String titulo,
                              @NotBlank @Size(min = 10, max = 4000) String descripcion,
                              @NotNull Impacto impacto,
                              @Size(max = 4000) String medidas,
                              UUID responsableId,
                              @NotNull OffsetDateTime detectadoEn) { }

    /** Cambio de estado/medidas. {@code revision} puede ir tambien en If-Match. */
    public record CambioRequest(@NotNull EstadoIncidente estado, Impacto impacto, @Size(max = 4000) String medidas,
                                UUID responsableId, OffsetDateTime contenidoEn, OffsetDateTime cerradoEn,
                                Integer revision) { }

    private final IncidenteService servicio;
    private final AutorizacionRecurso autorizacion;

    public IncidenteController(IncidenteService servicio, AutorizacionRecurso autorizacion) {
        this.servicio = servicio;
        this.autorizacion = autorizacion;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.pleno('PRIVACIDAD')")
    @Operation(summary = "PRI-07 Registra un incidente (responsable, impacto, medidas, fechas; sin datos personales)")
    public Incidente registrar(@Valid @RequestBody AltaRequest r) {
        return servicio.registrar(autorizacion.sesion(), new IncidenteService.Alta(r.titulo(), r.descripcion(),
                r.impacto(), r.medidas(), r.responsableId(), r.detectadoEn()));
    }

    @GetMapping
    @PreAuthorize("@perm.pleno('PRIVACIDAD')")
    @Operation(summary = "PRI-08 Incidentes del bufete (abiertos primero)")
    public List<Incidente> listar(@RequestParam(required = false) EstadoIncidente estado) {
        return servicio.listar(autorizacion.sesion(), estado);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@perm.pleno('PRIVACIDAD')")
    @Operation(summary = "PRI-08 Detalle de un incidente")
    public Incidente obtener(@PathVariable UUID id) {
        return servicio.obtener(autorizacion.sesion(), id);
    }

    @PutMapping("/{id}")
    @PreAuthorize("@perm.pleno('PRIVACIDAD')")
    @Operation(summary = "PRI-09 Actualiza estado, impacto, medidas o responsable (con revision)")
    public Incidente actualizar(@PathVariable UUID id, @Valid @RequestBody CambioRequest r,
                                @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        int revision = RevisionHttp.resolver(ifMatch, r.revision());
        return servicio.actualizar(autorizacion.sesion(), id, new IncidenteService.Cambio(r.estado(), r.impacto(),
                r.medidas(), r.responsableId(), r.contenidoEn(), r.cerradoEn()), revision);
    }
}
