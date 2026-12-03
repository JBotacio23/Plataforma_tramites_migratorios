package pa.tramites.portal.seguimiento.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.comun.IdempotenciaService;
import pa.tramites.portal.comun.IdempotenciaService.Resultado;
import pa.tramites.portal.comun.RevisionHttp;
import pa.tramites.portal.seguimiento.app.SeguimientoService;
import pa.tramites.portal.seguimiento.dominio.SeguimientoVistas.LineaActuaciones;
import pa.tramites.portal.seguimiento.dominio.SeguimientoVistas.ResultadoActuacion;
import pa.tramites.portal.seguimiento.dominio.TipoActuacion;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/**
 * SNM-01/02: seguimiento ante el SNM. "Registrar presentacion" ANOTA lo que el abogado hizo fuera del sistema: la
 * plataforma no envia nada al SNM. Exige poder vigente, idempotencia y la revision del expediente.
 */
@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(name = "Seguimiento SNM")
public class SeguimientoController {

    /** Actuacion a registrar; {@code fechaEfectiva} y {@code fechaCita}: AAAA-MM-DD o fecha-hora ISO con zona. */
    public record ActuacionRequest(@NotNull TipoActuacion tipo, String fechaEfectiva, String fechaCita, String referencia,
                                   String detalle, Boolean requiereSubsanacion, Integer revision) { }

    private final SeguimientoService seguimiento;
    private final AutorizacionRecurso autorizacion;

    public SeguimientoController(SeguimientoService seguimiento, AutorizacionRecurso autorizacion) {
        this.seguimiento = seguimiento;
        this.autorizacion = autorizacion;
    }

    @PostMapping("/expedientes/{id}/actuaciones")
    @PreAuthorize("@perm.puede('REGISTRAR_ACTUACION')")
    @Operation(summary = "SNM-01 Registra una actuacion (presentacion, cita, notificacion, en tramite, resolucion, cierre); exige poder vigente")
    public ResponseEntity<ResultadoActuacion> registrar(@PathVariable UUID id, @Valid @RequestBody ActuacionRequest c,
                                                        @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                                        @RequestHeader(value = "Idempotency-Key", required = false) String clave) {
        String k = IdempotenciaService.clave(clave);
        int revision = RevisionHttp.resolver(ifMatch, c.revision());
        Resultado<ResultadoActuacion> r = seguimiento.registrar(autorizacion.sesion(), id,
                new SeguimientoService.Solicitud(c.tipo(), c.fechaEfectiva(), c.fechaCita(), c.referencia(), c.detalle(),
                        c.requiereSubsanacion(), revision), revision, k);
        ResponseEntity.BodyBuilder b = ResponseEntity.status(HttpStatus.CREATED);
        if (r.repetido()) {
            b.header("Idempotent-Replay", "true");
        }
        return b.body(r.cuerpo());
    }

    @GetMapping("/expedientes/{id}/actuaciones")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "SNM-02 Linea de actuaciones del caso (autor y fecha; no es una asignacion)")
    public LineaActuaciones linea(@PathVariable UUID id) {
        return seguimiento.linea(autorizacion.sesion(), id);
    }
}
