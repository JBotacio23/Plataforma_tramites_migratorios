package pa.tramites.portal.revision.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.comun.IdempotenciaService;
import pa.tramites.portal.comun.IdempotenciaService.Resultado;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.comun.RevisionHttp;
import pa.tramites.portal.revision.app.RevisionService;
import pa.tramites.portal.revision.app.SubsanacionService;
import pa.tramites.portal.revision.dominio.RevisionVistas.BandejaItem;
import pa.tramites.portal.revision.dominio.RevisionVistas.DecisionDocumento;
import pa.tramites.portal.revision.dominio.RevisionVistas.DecisionVista;
import pa.tramites.portal.revision.dominio.RevisionVistas.Preflight;
import pa.tramites.portal.revision.dominio.RevisionVistas.Remision;
import pa.tramites.portal.revision.dominio.RevisionVistas.ResultadoExpediente;
import pa.tramites.portal.revision.dominio.RevisionVistas.Subsanacion;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/**
 * REV-01..09: remitir, bandeja, aceptar/observar, preflight, aprobar, observar expediente, subsanar y decisiones. Las
 * escrituras criticas exigen {@code Idempotency-Key} y la revision del registro; remitir NO comunica nada al SNM.
 */
@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(name = "Revision")
public class RevisionController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final String IF_MATCH = "If-Match";
    private static final String REPLAY = "Idempotent-Replay";

    /** Revision del registro (version del formulario al remitir; del expediente en el resto). */
    public record RevisionRequest(Integer revision) { }

    /** Observacion con motivo obligatorio (y la revision del expediente cuando es del expediente). */
    public record ObservacionRequest(String motivo, Integer revision) { }

    private final RevisionService revision;
    private final SubsanacionService subsanacion;
    private final AutorizacionRecurso autorizacion;

    public RevisionController(RevisionService revision, SubsanacionService subsanacion, AutorizacionRecurso autorizacion) {
        this.revision = revision;
        this.subsanacion = subsanacion;
        this.autorizacion = autorizacion;
    }

    @PostMapping("/expedientes/{id}/remitir")
    @PreAuthorize("@perm.puede('REMITIR_REVISION')")
    @Operation(summary = "REV-01 Remite a revision interna: verifica requeridos, congela el contenido (hash); no comunica con el SNM")
    public ResponseEntity<Remision> remitir(@PathVariable UUID id, @RequestBody(required = false) RevisionRequest c,
                                            @RequestHeader(value = IF_MATCH, required = false) String ifMatch,
                                            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String clave) {
        String k = IdempotenciaService.clave(clave);
        return respuestaOk(revision.remitir(autorizacion.sesion(), id, RevisionHttp.resolver(ifMatch, c == null ? null : c.revision()), k));
    }

    @GetMapping("/revision/bandeja")
    @PreAuthorize("@perm.puede('REVISAR_APROBAR')")
    @Operation(summary = "REV-02 Casos asignados al revisor para revision")
    public Pagina<BandejaItem> bandeja(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return revision.bandeja(autorizacion.sesion(), page, size);
    }

    @PostMapping("/adjuntos/{id}/aceptar")
    @PreAuthorize("@perm.puede('REVISAR_APROBAR')")
    @Operation(summary = "REV-03 Acepta un documento (revisor independiente, D05)")
    public DecisionDocumento aceptar(@PathVariable String id) {
        return revision.aceptar(autorizacion.sesion(), id);
    }

    @PostMapping("/adjuntos/{id}/observar")
    @PreAuthorize("@perm.puede('REVISAR_APROBAR')")
    @Operation(summary = "REV-04 Observa un documento con motivo obligatorio")
    public DecisionDocumento observar(@PathVariable String id, @RequestBody(required = false) ObservacionRequest c) {
        return revision.observar(autorizacion.sesion(), id, c == null ? null : c.motivo());
    }

    @GetMapping("/expedientes/{id}/preflight-aprobacion")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "REV-05 Lista de bloqueos y advertencias de la aprobacion")
    public Preflight preflight(@PathVariable UUID id) {
        return revision.preflight(autorizacion.sesion(), id);
    }

    @PostMapping("/expedientes/{id}/aprobar")
    @PreAuthorize("@perm.puede('REVISAR_APROBAR')")
    @Operation(summary = "REV-06 Aprueba (LISTO_PARA_PRESENTAR); rechaza la autoaprobacion aunque no se use la interfaz")
    public ResponseEntity<ResultadoExpediente> aprobar(@PathVariable UUID id, @RequestBody(required = false) RevisionRequest c,
                                                       @RequestHeader(value = IF_MATCH, required = false) String ifMatch,
                                                       @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String clave) {
        String k = IdempotenciaService.clave(clave);
        return respuestaOk(revision.aprobar(autorizacion.sesion(), id, RevisionHttp.resolver(ifMatch, c == null ? null : c.revision()), k));
    }

    @PostMapping("/expedientes/{id}/observar")
    @PreAuthorize("@perm.puede('REVISAR_APROBAR')")
    @Operation(summary = "REV-07 Observa el expediente: REQUIERE_SUBSANACION, con motivo")
    public ResponseEntity<ResultadoExpediente> observarExpediente(@PathVariable UUID id,
                                                                  @RequestBody(required = false) ObservacionRequest c,
                                                                  @RequestHeader(value = IF_MATCH, required = false) String ifMatch,
                                                                  @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String clave) {
        String k = IdempotenciaService.clave(clave);
        return respuestaOk(revision.observarExpediente(autorizacion.sesion(), id, c == null ? null : c.motivo(),
                RevisionHttp.resolver(ifMatch, c == null ? null : c.revision()), k));
    }

    @PostMapping("/expedientes/{id}/subsanacion")
    @PreAuthorize("@perm.puede('REMITIR_REVISION')")
    @Operation(summary = "REV-08 Crea una NUEVA version BORRADOR enlazada al origen; conserva la remitida / presentada")
    public ResponseEntity<Subsanacion> subsanar(@PathVariable UUID id, @RequestBody(required = false) RevisionRequest c,
                                                @RequestHeader(value = IF_MATCH, required = false) String ifMatch,
                                                @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String clave) {
        String k = IdempotenciaService.clave(clave);
        return respuesta(subsanacion.crear(autorizacion.sesion(), id, RevisionHttp.resolver(ifMatch, c == null ? null : c.revision()), k));
    }

    @GetMapping("/expedientes/{id}/decisiones")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "REV-09 Decisiones con fecha, actor y evidencia afectada")
    public List<DecisionVista> decisiones(@PathVariable UUID id) {
        return revision.decisiones(autorizacion.sesion(), id);
    }

    private static <T> ResponseEntity<T> respuesta(Resultado<T> r) {
        ResponseEntity.BodyBuilder b = ResponseEntity.status(HttpStatus.CREATED);
        if (r.repetido()) {
            b.header(REPLAY, "true");
        }
        return b.body(r.cuerpo());
    }

    private static <T> ResponseEntity<T> respuestaOk(Resultado<T> r) {
        ResponseEntity.BodyBuilder b = ResponseEntity.ok();
        if (r.repetido()) {
            b.header(REPLAY, "true");
        }
        return b.body(r.cuerpo());
    }
}
