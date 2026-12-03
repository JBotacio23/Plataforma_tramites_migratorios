package pa.tramites.portal.reportes.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.reportes.app.ReportesService;
import pa.tramites.portal.reportes.dominio.FormatoInforme;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Comparacion;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Disponibilidad;
import pa.tramites.portal.reportes.dominio.ReportesVistas.LineaBase;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Preparacion;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Reutilizacion;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Subsanaciones;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Tablero;
import pa.tramites.portal.reportes.dominio.TipoInforme;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/**
 * MET-01..09 (HU-130, HU-N01 = HU-137..143). El tablero de inicio lo ve cualquier miembro con cartera (solo cuenta lo
 * que le esta autorizado); los indicadores e informes, el administrador y el auditor (permiso REPORTES). La linea base
 * solo la registra el administrador (nivel pleno).
 */
@RestController
@RequestMapping("/api/v1/reportes")
@Tag(name = "Reportes")
public class ReportesController {

    /** MET-03. */
    public record LineaBaseRequest(@NotNull LocalDate desde, @NotNull LocalDate hasta, @Min(0) int muestra,
                                   @NotBlank @Size(min = 10, max = 2000) String metodo,
                                   @DecimalMin("0") BigDecimal tiempoMedianoMin,
                                   @Size(max = 2000) String observaciones) { }

    private final ReportesService servicio;
    private final AutorizacionRecurso autorizacion;

    public ReportesController(ReportesService servicio, AutorizacionRecurso autorizacion) {
        this.servicio = servicio;
        this.autorizacion = autorizacion;
    }

    @GetMapping("/tablero")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "MET-01 Contadores de la cartera autorizada (HU-130)")
    public Tablero tablero() {
        return servicio.tablero(autorizacion.sesion());
    }

    @GetMapping("/linea-base")
    @PreAuthorize("@perm.puede('REPORTES')")
    @Operation(summary = "MET-02 Líneas base registradas (la más reciente primero)")
    public List<LineaBase> lineasBase() {
        return servicio.lineasBase(autorizacion.sesion());
    }

    @PostMapping("/linea-base")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.pleno('REPORTES')")
    @Operation(summary = "MET-03 Registra la línea base (medición previa, con método y muestra)")
    public LineaBase registrarLineaBase(@Valid @RequestBody LineaBaseRequest r) {
        return servicio.registrarLineaBase(autorizacion.sesion(), new ReportesService.AltaLineaBase(r.desde(),
                r.hasta(), r.muestra(), r.metodo(), r.tiempoMedianoMin(), r.observaciones()));
    }

    @GetMapping("/preparacion")
    @PreAuthorize("@perm.puede('REPORTES')")
    @Operation(summary = "MET-04 Tiempo de preparación (mediana) con exclusiones explicadas")
    public Preparacion preparacion(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return servicio.preparacion(autorizacion.sesion(), ReportesService.periodo(desde, hasta));
    }

    @GetMapping("/subsanaciones")
    @PreAuthorize("@perm.puede('REPORTES')")
    @Operation(summary = "MET-05 Subsanaciones por requisito (casos vs observaciones)")
    public Subsanaciones subsanaciones(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return servicio.subsanaciones(autorizacion.sesion(), ReportesService.periodo(desde, hasta));
    }

    @GetMapping("/reutilizacion")
    @PreAuthorize("@perm.puede('REPORTES')")
    @Operation(summary = "MET-06 Cargas evitadas por reutilización, con evidencia")
    public Reutilizacion reutilizacion(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return servicio.reutilizacion(autorizacion.sesion(), ReportesService.periodo(desde, hasta));
    }

    @GetMapping("/disponibilidad-entidades")
    @PreAuthorize("@perm.puede('REPORTES')")
    @Operation(summary = "MET-07 Disponibilidad de TE/CSS/RP separando simulado, manual y sin conexión")
    public Disponibilidad disponibilidad(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return servicio.disponibilidad(autorizacion.sesion(), ReportesService.periodo(desde, hasta));
    }

    @GetMapping("/comparacion")
    @PreAuthorize("@perm.puede('REPORTES')")
    @Operation(summary = "MET-08 Línea base vs periodo actual (no atribuye reducción al SNM)")
    public Comparacion comparacion(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return servicio.comparacion(autorizacion.sesion(), ReportesService.periodo(desde, hasta));
    }

    @GetMapping("/exportar")
    @PreAuthorize("@perm.puede('REPORTES')")
    @Operation(summary = "MET-09 Exporta un informe en CSV o JSON (queda registrado)")
    public ResponseEntity<String> exportar(@RequestParam TipoInforme tipo,
                                           @RequestParam(defaultValue = "CSV") FormatoInforme formato,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        ReportesService.Informe i = servicio.exportar(autorizacion.sesion(), tipo, formato,
                ReportesService.periodo(desde, hasta));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(i.nombreArchivo(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(new MediaType(MediaType.parseMediaType(i.tipoContenido()), StandardCharsets.UTF_8))
                .body(i.contenido());
    }
}
