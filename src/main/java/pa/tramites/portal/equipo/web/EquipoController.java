package pa.tramites.portal.equipo.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.auth.app.RecuperacionService;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.equipo.app.EquipoService;
import pa.tramites.portal.equipo.app.InvitacionService;
import pa.tramites.portal.equipo.app.MatrizPermisosService;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.equipo.dominio.InvitacionBufete;
import pa.tramites.portal.equipo.dominio.Miembro;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.Rol;

/** EQP-03..06, 09..15 y AUT-07: gestion del personal. Administrar el equipo es nivel P solo para el Administrador. */
@RestController
@RequestMapping("/api/v1/equipo")
@Validated
@Tag(name = "Equipo")
public class EquipoController {

    /** Invitacion de un integrante. */
    public record InvitacionRequest(@NotBlank @Email @Size(max = 254) String email, @NotEmpty Set<Rol> roles) { }

    /** Reemplazo del conjunto de roles con control de concurrencia. */
    public record RolesRequest(@NotEmpty Set<Rol> roles, @NotNull Integer revision) { }

    /** Motivo opcional de la desactivacion. */
    public record DesactivarRequest(@Size(max = 300) String motivo) { }

    /** Fuente y vigencia de idoneidad; ambos nulos limpian el registro. */
    public record IdoneidadRequest(@Size(max = 120) String referencia, LocalDate vigenteHasta) { }

    private final EquipoService equipo;
    private final InvitacionService invitaciones;
    private final RecuperacionService recuperacion;
    private final MatrizPermisosService matriz;
    private final AutorizacionRecurso autorizacion;
    private final pa.tramites.portal.auth.app.DosFactoresService dosFactores;

    public EquipoController(EquipoService equipo, InvitacionService invitaciones, RecuperacionService recuperacion,
                            MatrizPermisosService matriz, AutorizacionRecurso autorizacion,
                            pa.tramites.portal.auth.app.DosFactoresService dosFactores) {
        this.dosFactores = dosFactores;
        this.equipo = equipo;
        this.invitaciones = invitaciones;
        this.recuperacion = recuperacion;
        this.matriz = matriz;
        this.autorizacion = autorizacion;
    }

    @GetMapping("/miembros")
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EQP-03 Personal, roles y actividad")
    public Pagina<Miembro> listar(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return equipo.listar(autorizacion.sesion(), page, size);
    }

    @PostMapping("/invitaciones")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EQP-04 Invitación de un solo uso que caduca (el enlace se muestra una vez)")
    public InvitacionService.Creacion invitar(@Valid @RequestBody InvitacionRequest cuerpo) {
        return invitaciones.crear(autorizacion.sesion(), cuerpo.email(), cuerpo.roles());
    }

    @GetMapping("/invitaciones")
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EQP-05 Invitaciones pendientes/caducadas/aceptadas/revocadas")
    public List<InvitacionBufete> listarInvitaciones(
            @RequestParam(required = false) @Pattern(regexp = "^(PENDIENTE|ACEPTADA|CADUCADA|REVOCADA)$") String estado) {
        return invitaciones.listar(autorizacion.sesion(), estado);
    }

    @DeleteMapping("/invitaciones/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EQP-06 Revoca una invitación pendiente")
    public void revocar(@PathVariable UUID id) {
        invitaciones.revocar(autorizacion.sesion(), id);
    }

    @PostMapping("/miembros/{id}/desactivar")
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EQP-09 La cuenta deja de operar; sus casos se conservan")
    public Miembro desactivar(@PathVariable UUID id, @Valid @RequestBody(required = false) DesactivarRequest cuerpo) {
        return equipo.desactivar(autorizacion.sesion(), id, cuerpo == null ? null : cuerpo.motivo());
    }

    @PostMapping("/miembros/{id}/reactivar")
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EQP-10 Reactiva una cuenta desactivada")
    public Miembro reactivar(@PathVariable UUID id) {
        return equipo.reactivar(autorizacion.sesion(), id);
    }

    @PutMapping("/miembros/{id}/roles")
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EQP-11 Cambia los roles respetando la matriz; nunca deja al bufete sin administrador")
    public Miembro cambiarRoles(@PathVariable UUID id, @Valid @RequestBody RolesRequest cuerpo) {
        return equipo.cambiarRoles(autorizacion.sesion(), id, cuerpo.roles(), cuerpo.revision());
    }

    @PatchMapping("/miembros/{id}/idoneidad")
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EQP-12 Registra fuente y vigencia de la idoneidad profesional")
    public Miembro idoneidad(@PathVariable UUID id, @Valid @RequestBody IdoneidadRequest cuerpo) {
        return equipo.actualizarIdoneidad(autorizacion.sesion(), id, cuerpo.referencia(), cuerpo.vigenteHasta());
    }

    @GetMapping("/matriz-permisos")
    @Operation(summary = "EQP-13 Matriz rol x operación (sin rol \"socio\")")
    public MatrizPermisosService.Matriz matrizPermisos() {
        autorizacion.sesion();
        return matriz.matriz();
    }

    @GetMapping("/miembros/{id}/casos-pendientes")
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "EQP-14 Clientes y expedientes a reasignar tras desactivar")
    public EquipoService.CasosPendientes casosPendientes(@PathVariable UUID id) {
        return equipo.casosPendientes(autorizacion.sesion(), id);
    }

    @GetMapping("/selector")
    @Operation(summary = "EQP-15 Lista mínima (id, nombre) de candidatos activos por rol; idoneos=true exige idoneidad vigente")
    public List<MiembroRepositorio.Candidato> selector(@RequestParam(required = false) Rol rol,
                                                      @RequestParam(defaultValue = "false") boolean idoneos) {
        return equipo.selector(autorizacion.sesion(), rol, idoneos);
    }

    @PostMapping("/miembros/{id}/restablecer-2fa")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "AUT-13 Restablece el segundo factor de otro integrante tras validar su identidad")
    public void restablecerDosFactores(@PathVariable UUID id, @Valid @RequestBody RestablecerDosFactoresRequest cuerpo) {
        dosFactores.restablecerMiembro(autorizacion.sesion(), id, cuerpo.motivo(), cuerpo.evidencia());
    }

    /** Validacion de identidad que justifica el restablecimiento (queda auditada). */
    public record RestablecerDosFactoresRequest(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 300) String motivo,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 300) String evidencia) { }

    @PostMapping("/miembros/{id}/enlace-recuperacion")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "AUT-07 Genera un enlace de recuperación (se muestra una sola vez)")
    public RecuperacionService.Enlace enlaceRecuperacion(@PathVariable UUID id) {
        return recuperacion.generarParaMiembro(autorizacion.sesion(), id);
    }
}
