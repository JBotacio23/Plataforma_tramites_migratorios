package pa.tramites.portal.clientes.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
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
import pa.tramites.portal.clientes.app.ClienteService;
import pa.tramites.portal.clientes.app.DelegacionService;
import pa.tramites.portal.clientes.dominio.AsignacionVista;
import pa.tramites.portal.clientes.dominio.ClienteAdmin;
import pa.tramites.portal.clientes.dominio.ClienteEstado;
import pa.tramites.portal.clientes.dominio.ClienteResumen;
import pa.tramites.portal.clientes.dominio.DelegacionVista;
import pa.tramites.portal.clientes.dominio.FichaCliente;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.comun.RevisionHttp;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** CLI-01..13: cartera y ficha de clientes, titularidad, archivado y delegaciones. Sin logica: delega en servicios. */
@RestController
@RequestMapping("/api/v1/clientes")
@Validated
@Tag(name = "Clientes")
public class ClienteController {

    private static final String PATRON_ESTADO = "^(ACTIVO|ARCHIVADO|TODOS)$";
    private static final String IF_MATCH = "If-Match";

    /** Alta de cliente (CLI-01). {@code ruex} es opcional; {@code abogadoTitularId} solo lo usa el administrador. */
    public record AltaRequest(
            @NotBlank @Size(max = 120) String nombres,
            @NotBlank @Size(max = 120) String apellidos,
            LocalDate fechaNacimiento,
            @NotNull Short nacionalidadId,
            @NotBlank @Size(max = 40) String pasaporte,
            @Size(max = 30) String ruex,
            @Size(max = 40) String telefono,
            @Email @Size(max = 254) String emailContacto,
            @Size(max = 300) String direccionPa,
            UUID abogadoTitularId) { }

    /** Correccion de datos (CLI-04): requiere la revision vigente (cuerpo o If-Match). */
    public record ActualizarRequest(
            @NotBlank @Size(max = 120) String nombres,
            @NotBlank @Size(max = 120) String apellidos,
            LocalDate fechaNacimiento,
            @NotNull Short nacionalidadId,
            @NotBlank @Size(max = 40) String pasaporte,
            @Size(max = 40) String telefono,
            @Email @Size(max = 254) String emailContacto,
            @Size(max = 300) String direccionPa,
            Integer revision) { }

    /** Registro o limpieza del RUEX (CLI-05); {@code ruex} nulo o vacio lo limpia. */
    public record RuexRequest(@Size(max = 30) String ruex, Integer revision) { }

    /** Reasignacion de titular (CLI-07): motivo obligatorio. */
    public record TitularRequest(@NotNull UUID titularId, @NotBlank @Size(max = 300) String motivo, Integer revision) { }

    /** Archivar / reactivar con revision opcional. */
    public record EstadoRequest(Integer revision) { }

    /** Nueva delegacion (CLI-11). */
    public record DelegacionRequest(@NotNull UUID asistenteId, UUID expedienteId, Boolean permiteEdicion,
                                    OffsetDateTime hasta) { }

    private final ClienteService clientes;
    private final DelegacionService delegaciones;
    private final AutorizacionRecurso autorizacion;

    public ClienteController(ClienteService clientes, DelegacionService delegaciones, AutorizacionRecurso autorizacion) {
        this.clientes = clientes;
        this.delegaciones = delegaciones;
        this.autorizacion = autorizacion;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.puede('CREAR_CORREGIR_CLIENTE') or @perm.pleno('ASIGNAR_TITULAR_RESPONSABLE')")
    @Operation(summary = "CLI-01 Alta de cliente con titular obligatorio; sin RUEX ni cuenta")
    public FichaCliente crear(@Valid @RequestBody AltaRequest c) {
        var datos = new ClienteService.DatosCliente(c.nombres(), c.apellidos(), c.fechaNacimiento(), c.nacionalidadId(),
                c.pasaporte(), c.telefono(), c.emailContacto(), c.direccionPa());
        return clientes.crear(autorizacion.sesion(), new ClienteService.AltaCliente(datos, c.ruex(), c.abogadoTitularId()));
    }

    @GetMapping
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "CLI-02 Cartera autorizada: q (nombre/apellido), ruex, estado, titularId; total posterior a permisos")
    public Pagina<ClienteResumen> listar(@RequestParam(required = false) @Size(max = 120) String q,
                                         @RequestParam(required = false) @Size(max = 30) String ruex,
                                         @RequestParam(defaultValue = "ACTIVO") @Pattern(regexp = PATRON_ESTADO) String estado,
                                         @RequestParam(required = false) UUID titularId,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        ClienteEstado filtro = "TODOS".equals(estado) ? null : ClienteEstado.valueOf(estado);
        return clientes.listar(autorizacion.sesion(), q, ruex, filtro, titularId, page, size);
    }

    @GetMapping("/duplicado")
    @PreAuthorize("@perm.puede('CREAR_CORREGIR_CLIENTE')")
    @Operation(summary = "CLI-06 Pre-chequeo de identidad duplicada (nacionalidad + pasaporte normalizado)")
    public ClienteService.ResultadoDuplicado duplicado(@RequestParam Short nacionalidad,
                                                       @RequestParam @Size(min = 1, max = 40) String pasaporte) {
        return clientes.duplicado(autorizacion.sesion(), nacionalidad, pasaporte);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "CLI-03 Ficha del cliente (identificador interno y RUEX separados)")
    public FichaCliente ficha(@PathVariable UUID id) {
        return clientes.ficha(autorizacion.sesion(), id);
    }

    @PutMapping("/{id}")
    @PreAuthorize("@perm.puede('CREAR_CORREGIR_CLIENTE')")
    @Operation(summary = "CLI-04 Corrige identidad y contacto con revision (If-Match o campo revision)")
    public FichaCliente actualizar(@PathVariable UUID id, @Valid @RequestBody ActualizarRequest c,
                                   @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        var datos = new ClienteService.DatosCliente(c.nombres(), c.apellidos(), c.fechaNacimiento(), c.nacionalidadId(),
                c.pasaporte(), c.telefono(), c.emailContacto(), c.direccionPa());
        return clientes.actualizar(autorizacion.sesion(), id, datos, RevisionHttp.resolver(ifMatch, c.revision()));
    }

    @PutMapping("/{id}/ruex")
    @PreAuthorize("@perm.puede('CREAR_CORREGIR_CLIENTE')")
    @Operation(summary = "CLI-05 Registra o limpia el RUEX (duplicado en el bufete: 409)")
    public FichaCliente ruex(@PathVariable UUID id, @Valid @RequestBody RuexRequest c,
                             @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        return clientes.actualizarRuex(autorizacion.sesion(), id, c.ruex(), RevisionHttp.resolver(ifMatch, c.revision()));
    }

    @PostMapping("/{id}/titular")
    @PreAuthorize("@perm.pleno('ASIGNAR_TITULAR_RESPONSABLE')")
    @Operation(summary = "CLI-07 El administrador asigna o reasigna el titular con motivo; conserva el anterior")
    public ClienteAdmin titular(@PathVariable UUID id, @Valid @RequestBody TitularRequest c,
                                @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        Integer revision = revisionOpcional(c.revision(), ifMatch);
        return clientes.reasignarTitular(autorizacion.sesion(), id, c.titularId(), c.motivo(), revision);
    }

    @GetMapping("/{id}/titularidad")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "CLI-08 Historial de titularidad: actor, fecha, titular nuevo y motivo")
    public List<AsignacionVista> titularidad(@PathVariable UUID id) {
        return clientes.titularidad(autorizacion.sesion(), id);
    }

    @PostMapping("/{id}/archivar")
    @PreAuthorize("@perm.puede('CREAR_CORREGIR_CLIENTE')")
    @Operation(summary = "CLI-09 Archiva sin borrar; rechaza si hay expedientes abiertos")
    public FichaCliente archivar(@PathVariable UUID id, @RequestBody(required = false) EstadoRequest c,
                                 @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        return clientes.archivar(autorizacion.sesion(), id, revisionOpcional(c, ifMatch));
    }

    @PostMapping("/{id}/reactivar")
    @PreAuthorize("@perm.puede('CREAR_CORREGIR_CLIENTE')")
    @Operation(summary = "CLI-10 Reactiva en la cartera del titular vigente sin duplicar")
    public FichaCliente reactivar(@PathVariable UUID id, @RequestBody(required = false) EstadoRequest c,
                                  @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        return clientes.reactivar(autorizacion.sesion(), id, revisionOpcional(c, ifMatch));
    }

    @PostMapping("/{id}/delegaciones")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.pleno('DELEGAR')")
    @Operation(summary = "CLI-11 Delega el cliente (o un caso) a un asistente activo del bufete")
    public DelegacionVista delegar(@PathVariable UUID id, @Valid @RequestBody DelegacionRequest c) {
        return delegaciones.otorgar(autorizacion.sesion(), id, new DelegacionService.Delegar(c.asistenteId(),
                c.expedienteId(), Boolean.TRUE.equals(c.permiteEdicion()), c.hasta()));
    }

    @GetMapping("/{id}/delegaciones")
    @PreAuthorize("@perm.pleno('DELEGAR')")
    @Operation(summary = "CLI-12 Delegaciones vigentes, vencidas y revocadas")
    public List<DelegacionVista> delegaciones(@PathVariable UUID id) {
        return delegaciones.listar(autorizacion.sesion(), id);
    }

    @DeleteMapping("/{id}/delegaciones/{did}")
    @PreAuthorize("@perm.pleno('DELEGAR')")
    @Operation(summary = "CLI-13 Revoca la delegacion; la siguiente peticion del asistente recibe 404")
    public DelegacionVista revocar(@PathVariable UUID id, @PathVariable UUID did,
                                   @RequestParam(required = false) @Size(max = 300) String motivo) {
        return delegaciones.revocar(autorizacion.sesion(), id, did, motivo);
    }

    private static Integer revisionOpcional(EstadoRequest cuerpo, String ifMatch) {
        return revisionOpcional(cuerpo == null ? null : cuerpo.revision(), ifMatch);
    }

    private static Integer revisionOpcional(Integer cuerpo, String ifMatch) {
        if (cuerpo != null) {
            return cuerpo;
        }
        return ifMatch == null || ifMatch.isBlank() ? null : RevisionHttp.resolver(ifMatch, null);
    }
}
