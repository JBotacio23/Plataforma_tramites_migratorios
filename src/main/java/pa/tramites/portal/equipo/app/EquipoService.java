package pa.tramites.portal.equipo.app;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.auth.app.SesionesService;
import pa.tramites.portal.clientes.app.CarteraAdminService;
import pa.tramites.portal.clientes.dominio.ClienteAdmin;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.equipo.dominio.Miembro;
import pa.tramites.portal.equipo.dominio.ReglasRoles;
import pa.tramites.portal.expedientes.app.ExpedienteService;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Admin;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Gestion del personal del bufete (HU-159, HU-160, HU-010-idoneidad). Todas las operaciones son del bufete de la
 * SESION (RLS + filtro explicito); un integrante de otro bufete se responde como 404 uniforme.
 */
@Service
@Transactional
public class EquipoService {
    private static final String OBJ_MIEMBRO = "MIEMBRO";


    private static final ZoneId PANAMA = ZoneId.of("America/Panama");

    /** Casos del integrante que requieren reasignacion: clientes (titular) y expedientes (responsable), minimizados. */
    public record CasosPendientes(UUID miembroId, List<ClienteAdmin> clientes, List<Admin> expedientes, long total,
                                  String nota) { }

    private final MiembroRepositorio miembros;
    private final AuditoriaService auditoria;
    private final SesionesService sesiones;
    private final CarteraAdminService cartera;
    private final ExpedienteService casos;

    public EquipoService(MiembroRepositorio miembros, AuditoriaService auditoria, SesionesService sesiones,
                         CarteraAdminService cartera, ExpedienteService casos) {
        this.cartera = cartera;
        this.casos = casos;
        this.miembros = miembros;
        this.auditoria = auditoria;
        this.sesiones = sesiones;
    }

    @Transactional(readOnly = true)
    public Pagina<Miembro> listar(UsuarioSesion admin, int pagina, int tamano) {
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        return new Pagina<>(miembros.listar(admin.bufeteId(), p, t), p, t, miembros.contar(admin.bufeteId()));
    }

    @Transactional(readOnly = true)
    public Miembro obtener(UsuarioSesion admin, UUID id) {
        return miembros.buscar(admin.bufeteId(), id).orElseThrow(ApiException::noEncontrado);
    }

    public Miembro desactivar(UsuarioSesion admin, UUID id, String motivo) {
        Miembro m = obtener(admin, id);
        if (id.equals(admin.usuarioId())) {
            throw ApiException.conflicto("AUTODESACTIVACION_PROHIBIDA", "No puede desactivar su propia cuenta.");
        }
        if (!m.activo()) {
            return m;
        }
        if (m.roles().contains(Rol.ADMINISTRADOR)
                && miembros.contarAdministradoresActivosExcepto(admin.bufeteId(), id) == 0) {
            throw ApiException.conflicto("ULTIMO_ADMINISTRADOR",
                    "El bufete debe conservar al menos un administrador activo.");
        }
        miembros.actualizarActivo(admin.bufeteId(), id, false);
        miembros.exigirRestriccionesInmediatas();
        sesiones.invalidarDe(id, null); // la cuenta deja de operar de inmediato; sus casos se conservan
        auditoria.registrarDe(admin, Acciones.MIEMBRO_DESACTIVADO, OBJ_MIEMBRO, id,
                Map.of("motivo", motivo == null ? "" : motivo));
        return obtener(admin, id);
    }

    public Miembro reactivar(UsuarioSesion admin, UUID id) {
        Miembro m = obtener(admin, id);
        if (!m.activo()) {
            miembros.actualizarActivo(admin.bufeteId(), id, true);
            auditoria.registrarDe(admin, Acciones.MIEMBRO_REACTIVADO, OBJ_MIEMBRO, id, Map.of());
        }
        return obtener(admin, id);
    }

    public Miembro cambiarRoles(UsuarioSesion admin, UUID id, Set<Rol> roles, int revision) {
        ReglasRoles.validar(roles);
        Miembro m = obtener(admin, id);
        if (m.revision() != revision) {
            throw ApiException.conflictoRevision(m.revision());
        }
        if (m.activo() && m.roles().contains(Rol.ADMINISTRADOR) && !roles.contains(Rol.ADMINISTRADOR)
                && miembros.contarAdministradoresActivosExcepto(admin.bufeteId(), id) == 0) {
            throw ApiException.conflicto("ULTIMO_ADMINISTRADOR",
                    "El bufete debe conservar al menos un administrador activo.");
        }
        if (miembros.tocarRevision(admin.bufeteId(), id, revision) == 0) {
            throw ApiException.conflictoRevision(obtener(admin, id).revision());
        }
        miembros.borrarRoles(admin.bufeteId(), id);
        miembros.insertarRoles(admin.bufeteId(), id, roles);
        miembros.exigirRestriccionesInmediatas();
        // Los roles viajan en la sesion: se cierran las sesiones para que el cambio rija de inmediato.
        sesiones.invalidarDe(id, null);
        auditoria.registrarDe(admin, Acciones.ROLES_CAMBIADOS, OBJ_MIEMBRO, id,
                Map.of("anteriores", m.roles().stream().map(Enum::name).toList(),
                        "nuevos", roles.stream().map(Enum::name).sorted().toList()));
        return obtener(admin, id);
    }

    /** EQP-12: registra la fuente y vigencia de la idoneidad profesional (nulos = limpiar). */
    public Miembro actualizarIdoneidad(UsuarioSesion admin, UUID id, String referencia, LocalDate vigenteHasta) {
        Miembro m = obtener(admin, id);
        boolean limpiar = referencia == null && vigenteHasta == null;
        if (!limpiar) {
            if (referencia == null || referencia.isBlank() || vigenteHasta == null) {
                throw ApiException.invalido("IDONEIDAD_INCOMPLETA", "Indique la fuente y la fecha de vigencia.");
            }
            if (!m.roles().contains(Rol.ABOGADO)) {
                throw ApiException.invalido("IDONEIDAD_SOLO_ABOGADO",
                        "La idoneidad profesional solo aplica a integrantes con rol Abogado.");
            }
            if (vigenteHasta.isBefore(LocalDate.now(PANAMA))) {
                throw ApiException.invalido("IDONEIDAD_VENCIDA", "La vigencia de la idoneidad no puede estar en el pasado.");
            }
        }
        miembros.actualizarIdoneidad(admin.bufeteId(), id, limpiar ? null : referencia.trim(), vigenteHasta);
        auditoria.registrarDe(admin, Acciones.IDONEIDAD_ACTUALIZADA, OBJ_MIEMBRO, id,
                Map.of("vigenteHasta", vigenteHasta == null ? "" : vigenteHasta.toString(), "limpiada", limpiar));
        return obtener(admin, id);
    }

    @Transactional(readOnly = true)
    public CasosPendientes casosPendientes(UsuarioSesion admin, UUID id) {
        obtener(admin, id);
        List<ClienteAdmin> clientes = cartera.clientesDeTitular(admin.bufeteId(), id);
        List<Admin> expedientes = casos.expedientesDeResponsable(admin.bufeteId(), id);
        long total = clientes.size() + (long) expedientes.size();
        return new CasosPendientes(id, clientes, expedientes, total, total == 0
                ? "El integrante no tiene clientes ni expedientes a su cargo."
                : "Reasigne el titular de cada cliente (CLI-07) y el responsable de cada expediente (EXP-04).");
    }

    @Transactional(readOnly = true)
    public List<MiembroRepositorio.Candidato> selector(UsuarioSesion u, Rol rol, boolean soloIdoneos) {
        if (u.bufeteId() == null) {
            return List.of();
        }
        return miembros.selector(u.bufeteId(), rol, soloIdoneos);
    }
}
