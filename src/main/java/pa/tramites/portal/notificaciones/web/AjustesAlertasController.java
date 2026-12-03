package pa.tramites.portal.notificaciones.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.bufete.app.BufeteService;
import pa.tramites.portal.bufete.dominio.Bufete;
import pa.tramites.portal.comun.RevisionHttp;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** EXP-10 (HU-030): umbral configurable de "plazo cercano" del bufete. Solo el administrador. */
@RestController
@RequestMapping("/api/v1/bufete/ajustes/alertas")
@Tag(name = "Notificaciones")
public class AjustesAlertasController {

    /** Ajuste actual. */
    public record Ajuste(int umbralAlertaDias, int revision) { }

    /** Nuevo umbral (1..90 dias). {@code revision} puede ir tambien en If-Match. */
    public record AjusteRequest(@NotNull @Min(1) @Max(90) Integer umbralAlertaDias, Integer revision) { }

    private final BufeteService bufetes;
    private final AutorizacionRecurso autorizacion;

    public AjustesAlertasController(BufeteService bufetes, AutorizacionRecurso autorizacion) {
        this.bufetes = bufetes;
        this.autorizacion = autorizacion;
    }

    @GetMapping
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EXP-10 Umbral actual de plazo cercano")
    public Ajuste obtener() {
        return aAjuste(bufetes.obtener(autorizacion.sesion()));
    }

    @PutMapping
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EXP-10 Cambia el umbral de plazo cercano (con revision)")
    public Ajuste actualizar(@Valid @RequestBody AjusteRequest cuerpo,
                             @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        int revision = RevisionHttp.resolver(ifMatch, cuerpo.revision());
        return aAjuste(bufetes.actualizarUmbral(autorizacion.sesion(), cuerpo.umbralAlertaDias(), revision));
    }

    private static Ajuste aAjuste(Bufete b) {
        return new Ajuste(b.umbralAlertaDias(), b.revision());
    }
}
