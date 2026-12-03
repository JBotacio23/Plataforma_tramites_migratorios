package pa.tramites.portal.poder.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.ProblemaHttp;
import pa.tramites.portal.comun.RevisionHttp;
import pa.tramites.portal.documentos.dominio.ArchivoEntrante;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.ResultadoSubida;
import pa.tramites.portal.poder.app.PermisoActuar;
import pa.tramites.portal.poder.app.PoderDocumentoService;
import pa.tramites.portal.poder.app.PoderService;
import pa.tramites.portal.poder.dominio.PoderVistas.Poder;
import pa.tramites.portal.poder.dominio.PoderVistas.PuedeActuar;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/**
 * POD-01..07 y la comprobacion de actuar: poder del cliente. Registrar NO es asignar (D03); aprobar exige un revisor
 * independiente (D05); un poder pendiente, vencido o revocado no impide preparar, solo actuar (D04).
 */
@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(name = "Poder")
public class PoderController {

    private static final String IF_MATCH = "If-Match";
    private static final String PATRON_DECISION = "^(APROBAR|RECHAZAR)$";

    /** Poder a registrar; {@code abogadoId} nulo = el titular del cliente; {@code desde} nulo = hoy. */
    public record PoderRequest(UUID abogadoId, @NotBlank @Size(max = 300) String alcance,
                               @NotNull @Size(min = 1, max = 10) List<String> facultades, LocalDate desde, LocalDate hasta,
                               @Size(max = 200) String referenciaDocumental) { }

    /** Decision sobre un poder pendiente (APROBAR / RECHAZAR con motivo). */
    public record DecisionRequest(@NotNull @Pattern(regexp = PATRON_DECISION) String decision,
                                  @Size(max = 500) String motivo, Integer revision) { }

    /** Revocacion con motivo y revision. */
    public record RevocarPoderRequest(@NotBlank @Size(max = 500) String motivo, Integer revision) { }

    private final PoderService poderes;
    private final PoderDocumentoService documentos;
    private final PermisoActuar permisoActuar;
    private final AutorizacionRecurso autorizacion;

    public PoderController(PoderService poderes, PoderDocumentoService documentos, PermisoActuar permisoActuar,
                           AutorizacionRecurso autorizacion) {
        this.poderes = poderes;
        this.documentos = documentos;
        this.permisoActuar = permisoActuar;
        this.autorizacion = autorizacion;
    }

    @PostMapping("/clientes/{id}/poderes")
    @PreAuthorize("@perm.puede('REGISTRAR_PODER')")
    @Operation(summary = "POD-01 Registra un poder EN_REVISION (no es una asignacion)")
    public ResponseEntity<Poder> registrar(@PathVariable UUID id, @Valid @RequestBody PoderRequest c) {
        Poder p = poderes.registrar(autorizacion.sesion(), id, new PoderService.NuevoPoder(c.abogadoId(), c.alcance(),
                c.facultades(), c.desde(), c.hasta(), c.referenciaDocumental()));
        return ResponseEntity.status(HttpStatus.CREATED).body(p);
    }

    @PostMapping(path = "/poderes/{id}/documento", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@perm.puede('REGISTRAR_PODER')")
    @Operation(summary = "POD-02 Adjunta el archivo del poder (mismos controles que cualquier documento del cliente)")
    public ResponseEntity<Object> adjuntar(@PathVariable UUID id, @RequestPart("archivo") MultipartFile archivo,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate emitidoEn,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate venceEn) {
        ResultadoSubida r = documentos.adjuntar(autorizacion.sesion(), id, entrante(archivo), emitidoEn, venceEn);
        if (r.rechazado()) {
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(ProblemaHttp.cuerpo(HttpStatus.UNPROCESSABLE_ENTITY, "ARCHIVO_RECHAZADO",
                            "El archivo fue rechazado por el análisis de seguridad y no se adjuntó.",
                            List.of(new ApiException.Campo("archivo", "Rechazado por seguridad")),
                            Map.of("documentoId", r.documento().id().toString(), "motivo", String.valueOf(r.motivo()))));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    @GetMapping("/clientes/{id}/poderes")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "POD-03 Quien puede actuar y hasta cuando (vigente / vencido calculado)")
    public List<Poder> deCliente(@PathVariable UUID id) {
        return poderes.deCliente(autorizacion.sesion(), id);
    }

    @GetMapping("/poderes/pendientes")
    @PreAuthorize("@perm.puede('REVISAR_APROBAR')")
    @Operation(summary = "POD-05 Poderes por revisar (excluye los propios: independencia aplicada)")
    public List<Poder> pendientes() {
        return poderes.pendientes(autorizacion.sesion());
    }

    @GetMapping("/poderes/{id}")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "POD-04 Detalle del poder y sus decisiones")
    public Poder detalle(@PathVariable UUID id) {
        return poderes.detalle(autorizacion.sesion(), id);
    }

    @PostMapping("/poderes/{id}/decision")
    @PreAuthorize("@perm.puede('REVISAR_APROBAR')")
    @Operation(summary = "POD-06 APROBAR / RECHAZAR (motivo obligatorio); revisor distinto del abogado y de quien registro")
    public Poder decidir(@PathVariable UUID id, @Valid @RequestBody DecisionRequest c,
                         @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        return poderes.decidir(autorizacion.sesion(), id, "APROBAR".equals(c.decision()), c.motivo(),
                RevisionHttp.resolver(ifMatch, c.revision()));
    }

    @PostMapping("/poderes/{id}/revocar")
    @PreAuthorize("@perm.puede('REGISTRAR_PODER')")
    @Operation(summary = "POD-07 Revoca un poder aprobado con motivo; no borra actuaciones previas")
    public Poder revocar(@PathVariable UUID id, @Valid @RequestBody RevocarPoderRequest c,
                         @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        return poderes.revocar(autorizacion.sesion(), id, c.motivo(), RevisionHttp.resolver(ifMatch, c.revision()));
    }

    @GetMapping("/expedientes/{id}/puede-actuar")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "Extension: puede actuar en el expediente (asignacion + idoneidad + poder vigente), con motivos")
    public PuedeActuar puedeActuar(@PathVariable UUID id,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha,
                                   @RequestParam(required = false) @Size(max = 40) String facultad) {
        return permisoActuar.comprobar(id, fecha, facultad);
    }

    private static ArchivoEntrante entrante(MultipartFile archivo) {
        try {
            return new ArchivoEntrante(archivo.getOriginalFilename(), archivo.getContentType(), archivo.getBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
