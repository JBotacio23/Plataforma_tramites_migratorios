package pa.tramites.portal.expedientes.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.clientes.dominio.AsignacionVista;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.comun.RevisionHttp;
import pa.tramites.portal.expedientes.app.ExpedienteRepositorio;
import pa.tramites.portal.expedientes.app.ExpedienteService;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.AgendaItem;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Admin;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Detalle;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Resumen;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** EXP-01..11 y CLI-15: expedientes, vencimientos y agenda. Todos los listados respetan la cartera autorizada. */
@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(name = "Expedientes")
public class ExpedienteController {

    private static final String IF_MATCH = "If-Match";

    /** Apertura desde la ficha del cliente (EXP-01). */
    public record AbrirRequest(@NotNull UUID clienteId, @NotNull Short modalidadId) { }

    /** Reasignacion de responsable (EXP-04): solo el administrador, con motivo y revision. */
    public record ResponsableRequest(@NotNull UUID responsableId, @NotBlank @Size(max = 300) String motivo,
                                     Integer revision) { }

    /** Asignacion de revisor independiente (EXP-05). */
    public record RevisorRequest(@NotNull UUID revisorId, Integer revision) { }

    /** Fecha limite con motivo (EXP-06); ambos nulos la limpian. */
    public record VencimientoRequest(LocalDate venceEn, @Size(max = 300) String motivo, Integer revision) { }

    private final ExpedienteService expedientes;
    private final AutorizacionRecurso autorizacion;

    public ExpedienteController(ExpedienteService expedientes, AutorizacionRecurso autorizacion) {
        this.expedientes = expedientes;
        this.autorizacion = autorizacion;
    }

    @PostMapping("/expedientes")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.pleno('CREAR_EXPEDIENTE')")
    @Operation(summary = "EXP-01 Abre un caso desde la ficha: responsable inicial = titular; fija la version del formulario")
    public Detalle abrir(@Valid @RequestBody AbrirRequest c) {
        return expedientes.crear(autorizacion.sesion(), c.clienteId(), c.modalidadId());
    }

    @GetMapping("/expedientes")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "EXP-02 Casos autorizados con filtros combinables (fase, seguimiento, cliente, vencimiento, solo mios)")
    public Pagina<Resumen> listar(@RequestParam(required = false) Fase fase,
                                  @RequestParam(required = false) Seguimiento seguimiento,
                                  @RequestParam(required = false) UUID clienteId,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate venceHasta,
                                  @RequestParam(defaultValue = "false") boolean soloMios,
                                  @RequestParam(defaultValue = "false") boolean remitidos,
                                  @RequestParam(required = false) @Size(max = 120) String q,
                                  @RequestParam(defaultValue = "CREADO") ExpedienteRepositorio.Orden sort,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        var consulta = new ExpedienteService.Consulta(fase, seguimiento, clienteId, venceHasta, soloMios, q, sort, remitidos);
        return expedientes.listar(autorizacion.sesion(), consulta, page, size);
    }

    @GetMapping("/expedientes/vencidos")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "EXP-07 Casos vencidos por la fecha actual (excluye cerrados)")
    public Pagina<Resumen> vencidos(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return expedientes.vencidos(autorizacion.sesion(), page, size);
    }

    @GetMapping("/expedientes/{id}")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "EXP-03 Detalle: cabecera, fase y seguimiento separados, responsable, revisor y vencimiento")
    public Detalle detalle(@PathVariable UUID id) {
        return expedientes.detalle(autorizacion.sesion(), id);
    }

    @PostMapping("/expedientes/{id}/responsable")
    @PreAuthorize("@perm.pleno('ASIGNAR_TITULAR_RESPONSABLE')")
    @Operation(summary = "EXP-04 El administrador reasigna el responsable (abogado activo) con motivo y revision")
    public Admin responsable(@PathVariable UUID id, @Valid @RequestBody ResponsableRequest c,
                             @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        return expedientes.reasignarResponsable(autorizacion.sesion(), id, c.responsableId(), c.motivo(),
                RevisionHttp.resolver(ifMatch, c.revision()));
    }

    @PostMapping("/expedientes/{id}/revisor")
    @PreAuthorize("@perm.puede('REMITIR_REVISION')")
    @Operation(summary = "EXP-05 El responsable asigna un revisor independiente (no responsable ni preparador)")
    public Detalle revisor(@PathVariable UUID id, @Valid @RequestBody RevisorRequest c,
                           @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        return expedientes.asignarRevisor(autorizacion.sesion(), id, c.revisorId(), RevisionHttp.resolver(ifMatch, c.revision()));
    }

    @PostMapping("/expedientes/{id}/vencimiento")
    @PreAuthorize("@perm.puede('REMITIR_REVISION')")
    @Operation(summary = "EXP-06 Registra la fecha limite con motivo y revision")
    public Detalle vencimiento(@PathVariable UUID id, @Valid @RequestBody VencimientoRequest c,
                               @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        return expedientes.registrarVencimiento(autorizacion.sesion(), id, c.venceEn(), c.motivo(),
                RevisionHttp.resolver(ifMatch, c.revision()));
    }

    @GetMapping("/expedientes/{id}/asignaciones")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "EXP-09 Historial de responsable y revisor")
    public List<AsignacionVista> asignaciones(@PathVariable UUID id) {
        return expedientes.asignaciones(autorizacion.sesion(), id);
    }

    @GetMapping("/clientes/{id}/expedientes")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "CLI-15 Casos del cliente con responsable, fase y seguimiento")
    public Pagina<Resumen> delCliente(@PathVariable UUID id, @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size) {
        return expedientes.delCliente(autorizacion.sesion(), id, page, size);
    }

    @GetMapping("/agenda")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "EXP-11 Agenda: vencimientos y citas con rango de fechas inclusivo")
    public Pagina<AgendaItem> agenda(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "50") int size) {
        return expedientes.agenda(autorizacion.sesion(), desde, hasta, page, size);
    }

    @GetMapping("/agenda/citas")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "EXP-08 Citas futuras ordenadas del seguimiento SNM, con cliente y responsable autorizados")
    public Pagina<AgendaItem> citas(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return expedientes.citas(autorizacion.sesion(), page, size);
    }

    @GetMapping("/admin/expedientes")
    @PreAuthorize("@perm.pleno('ASIGNAR_TITULAR_RESPONSABLE')")
    @Operation(summary = "Extension: casos del bufete minimizados para el administrador (reasignar responsable)")
    public Pagina<Admin> admin(@RequestParam(required = false) UUID responsableId,
                               @RequestParam(required = false) UUID clienteId,
                               @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return expedientes.listarAdmin(responsableId, clienteId, page, size);
    }
}
