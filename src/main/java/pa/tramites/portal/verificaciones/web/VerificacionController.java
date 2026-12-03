package pa.tramites.portal.verificaciones.web;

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
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.verificaciones.app.AplicarVerificacionService;
import pa.tramites.portal.verificaciones.app.VerificacionService;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.ConsultaVista;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.ContratoVista;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.HistorialConsulta;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.VerificacionesExpediente;

/** VER-01..05 y VER-07: comprobaciones con TE, CSS y RP. Las escrituras exigen {@code Idempotency-Key}. */
@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(name = "Verificaciones")
public class VerificacionController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String REPLAY = "Idempotent-Replay";

    /** Requisito de verificacion a comprobar. */
    public record ComprobarRequest(@NotNull UUID requisitoId) { }

    /** Comprobacion manual: resultado COINCIDE o NO_COINCIDE con su fuente y referencia (HU-083). */
    public record ManualRequest(@NotNull UUID requisitoId, String resultado, String fuente, String referencia) { }

    private final AplicarVerificacionService aplicar;
    private final VerificacionService verificaciones;
    private final AutorizacionRecurso autorizacion;

    public VerificacionController(AplicarVerificacionService aplicar, VerificacionService verificaciones,
                                  AutorizacionRecurso autorizacion) {
        this.aplicar = aplicar;
        this.verificaciones = verificaciones;
        this.autorizacion = autorizacion;
    }

    @PostMapping("/expedientes/{id}/verificaciones")
    @PreAuthorize("@perm.puede('EJECUTAR_COMPROBACION')")
    @Operation(summary = "VER-01 Comprueba un requisito: transmite SOLO los campos minimos; con autorizacion vigente; idempotente")
    public ResponseEntity<ConsultaVista> comprobar(@PathVariable UUID id, @Valid @RequestBody ComprobarRequest c,
                                                   @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String clave) {
        String k = IdempotenciaService.clave(clave);
        return respuesta(aplicar.comprobar(autorizacion.sesion(), id, c.requisitoId(), k));
    }

    @GetMapping("/expedientes/{id}/verificaciones")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "VER-02 Estado vigente por requisito: Coincide / No coincide / Desconocido / Sin conexion / SIMULADO / Manual / Caducada")
    public VerificacionesExpediente ver(@PathVariable UUID id) {
        return verificaciones.ver(autorizacion.sesion(), id);
    }

    @GetMapping("/verificaciones/{id}/intentos")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "VER-03 Historial de intentos (estado, fecha, correlacion; sin datos personales)")
    public HistorialConsulta intentos(@PathVariable UUID id) {
        return verificaciones.historial(autorizacion.sesion(), id);
    }

    @PostMapping("/verificaciones/{id}/reintentar")
    @PreAuthorize("@perm.puede('EJECUTAR_COMPROBACION')")
    @Operation(summary = "VER-04 Reintento acotado (max_intentos) de una comprobacion Desconocida o Sin conexion")
    public ResponseEntity<ConsultaVista> reintentar(@PathVariable UUID id,
                                                    @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String clave) {
        return respuesta(aplicar.reintentar(autorizacion.sesion(), id, IdempotenciaService.clave(clave)));
    }

    @PostMapping("/expedientes/{id}/verificaciones/manual")
    @PreAuthorize("@perm.puede('EJECUTAR_COMPROBACION')")
    @Operation(summary = "VER-05 Registra una comprobacion manual (fuente, referencia, actor) identificada como MANUAL")
    public ResponseEntity<ConsultaVista> manual(@PathVariable UUID id, @Valid @RequestBody ManualRequest m,
                                                @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String clave) {
        String k = IdempotenciaService.clave(clave);
        return respuesta(verificaciones.registrarManual(autorizacion.sesion(), id,
                new VerificacionService.Manual(m.requisitoId(), m.resultado(), m.fuente(), m.referencia()), k));
    }

    @GetMapping("/expedientes/{id}/verificaciones/{rid}/contrato")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "VER-07 Vista previa de los campos minimos que se transmitirian")
    public ContratoVista contrato(@PathVariable UUID id, @PathVariable UUID rid) {
        return verificaciones.contrato(autorizacion.sesion(), id, rid);
    }

    private static ResponseEntity<ConsultaVista> respuesta(Resultado<ConsultaVista> r) {
        ResponseEntity.BodyBuilder b = ResponseEntity.status(HttpStatus.CREATED);
        if (r.repetido()) {
            b.header(REPLAY, "true");
        }
        return b.body(r.cuerpo());
    }
}
