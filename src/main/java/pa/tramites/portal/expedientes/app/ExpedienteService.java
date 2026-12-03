package pa.tramites.portal.expedientes.app;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.catalogo.app.CatalogoRepositorio;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Modalidad;
import pa.tramites.portal.clientes.app.ClienteRepositorio;
import pa.tramites.portal.clientes.dominio.AsignacionVista;
import pa.tramites.portal.clientes.dominio.ClienteEstado;
import pa.tramites.portal.clientes.dominio.FichaCliente;
import pa.tramites.portal.clientes.dominio.NormalizadorIdentidad;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.equipo.dominio.Miembro;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.AgendaItem;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Admin;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Base;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Detalle;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Permitidas;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Resumen;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.notificaciones.app.NotificacionService;
import pa.tramites.portal.notificaciones.dominio.Aviso;
import pa.tramites.portal.notificaciones.dominio.TipoNotificacion;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.NivelAcceso;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Expedientes (HU-009, 018..028, 031, 056; D02, D03, D05 parcial). El expediente se abre desde la ficha del titular con
 * el titular como responsable inicial y la version VIGENTE del formulario fijada para siempre. Reasignar responsable es
 * solo del administrador (nunca a un asistente); el revisor debe ser independiente (no responsable ni preparador).
 */
@Service
@Transactional
public class ExpedienteService {

    private static final String COD_CERRADO = "EXPEDIENTE_CERRADO";
    private static final String MSG_CERRADO = "El expediente está cerrado.";
    private static final String C_VENCE_EN = "venceEn";

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String OBJ_EXPEDIENTE = "EXPEDIENTE";
    private static final String CAMPO_MOTIVO = "motivo";
    private static final String CAMPO_REVISION = "revision";

    /** Orden de la lista: valores de {@link ExpedienteRepositorio.Orden}. */
    public record Consulta(Fase fase, Seguimiento seguimiento, UUID clienteId, LocalDate venceHasta, boolean soloMios,
                           String q, ExpedienteRepositorio.Orden orden, boolean soloRemitidos) { }

    private final ExpedienteRepositorio expedientes;
    private final ClienteRepositorio clientes;
    private final CatalogoRepositorio catalogo;
    private final MiembroRepositorio miembros;
    private final AutorizacionRecurso autorizacion;
    private final AuditoriaService auditoria;
    private final NotificacionService avisos;

    public ExpedienteService(ExpedienteRepositorio expedientes, ClienteRepositorio clientes, CatalogoRepositorio catalogo,
                             MiembroRepositorio miembros, AutorizacionRecurso autorizacion, AuditoriaService auditoria,
                             NotificacionService avisos) {
        this.expedientes = expedientes;
        this.clientes = clientes;
        this.catalogo = catalogo;
        this.miembros = miembros;
        this.autorizacion = autorizacion;
        this.auditoria = auditoria;
        this.avisos = avisos;
    }

    // ===== EXP-01 =====

    public Detalle crear(UsuarioSesion u, UUID clienteId, short modalidadId) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelCliente(clienteId);
        FichaCliente cliente = clientes.buscar(bufete, clienteId).orElseThrow(ApiException::noEncontrado);
        if (nivel != NivelAcceso.TITULAR || !u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo el abogado titular abre expedientes desde la ficha de su cliente.");
        }
        if (cliente.estado() == ClienteEstado.ARCHIVADO) {
            throw ApiException.conflicto("CLIENTE_ARCHIVADO", "El cliente está archivado; reactívelo para abrir un expediente.");
        }
        Modalidad modalidad = catalogo.modalidad(modalidadId).orElseThrow(() -> ApiException.invalido("MODALIDAD_INVALIDA",
                "La modalidad indicada no existe.", List.of(new ApiException.Campo("modalidadId", "No existe"))));
        if (!modalidad.creable()) {
            throw ApiException.conflicto("MODALIDAD_NO_CREABLE", modalidad.versionPublicadaId() == null
                    ? "La modalidad aún no tiene una versión publicada del formulario."
                    : "Las ampliaciones son visibles pero todavía no se pueden abrir.");
        }
        // Responsable inicial = titular (D02, HU-019); la version publicada VIGENTE queda fijada (HU-056).
        UUID id = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        String codigo = expedientes.siguienteCodigo();
        expedientes.insertar(new ExpedienteRepositorio.Nuevo(id, versionId, bufete, clienteId, codigo, modalidadId,
                modalidad.versionPublicadaId(), cliente.titularId(), u.usuarioId()));
        expedientes.crearRequisitos(bufete, versionId, modalidad.versionPublicadaId());
        auditoria.registrarDe(u, Acciones.EXPEDIENTE_CREADO, OBJ_EXPEDIENTE, id,
                Map.of("codigo", codigo, "clienteId", clienteId.toString(), "modalidad", modalidad.codigo(),
                        "formularioVersion", modalidad.versionPublicadaNumero()));
        return detalle(u, id);
    }

    // ===== EXP-02 / EXP-03 =====

    @Transactional(readOnly = true)
    public Pagina<Resumen> listar(UsuarioSesion u, Consulta c, int pagina, int tamano) {
        UUID bufete = autorizacion.bufeteDeSesion();
        exigirRolDeTrabajo(u);
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        var filtro = new ExpedienteRepositorio.Filtro(c.fase(), c.seguimiento(), c.clienteId(), c.venceHasta(),
                c.soloMios(), false, List.of(NormalizadorIdentidad.tokens(c.q())), c.soloRemitidos());
        ExpedienteRepositorio.Orden orden = c.orden() == null ? ExpedienteRepositorio.Orden.CREADO : c.orden();
        return new Pagina<>(expedientes.listar(bufete, filtro, orden, p, t), p, t, expedientes.contar(bufete, filtro));
    }

    /** CLI-15: casos del cliente que el usuario puede ver (con su responsable, fase y seguimiento). */
    @Transactional(readOnly = true)
    public Pagina<Resumen> delCliente(UsuarioSesion u, UUID clienteId, int pagina, int tamano) {
        autorizacion.nivelCliente(clienteId);
        UUID bufete = autorizacion.bufeteDeSesion();
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        var filtro = new ExpedienteRepositorio.Filtro(null, null, clienteId, null, false, false, List.of(), false);
        return new Pagina<>(expedientes.listar(bufete, filtro, ExpedienteRepositorio.Orden.CREADO, p, t), p, t,
                expedientes.contar(bufete, filtro));
    }

    /** EXP-07: vencidos por la fecha actual; los cerrados quedan excluidos. */
    @Transactional(readOnly = true)
    public Pagina<Resumen> vencidos(UsuarioSesion u, int pagina, int tamano) {
        UUID bufete = autorizacion.bufeteDeSesion();
        exigirRolDeTrabajo(u);
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        var filtro = new ExpedienteRepositorio.Filtro(null, null, null, null, false, true, List.of(), false);
        return new Pagina<>(expedientes.listar(bufete, filtro, ExpedienteRepositorio.Orden.VENCE, p, t), p, t,
                expedientes.contar(bufete, filtro));
    }

    @Transactional(readOnly = true)
    public Detalle detalle(UsuarioSesion u, UUID id) {
        NivelAcceso nivel = autorizacion.nivelExpediente(id);
        Detalle d = expedientes.detalle(autorizacion.bufeteDeSesion(), id).orElseThrow(ApiException::noEncontrado);
        boolean responsable = d.responsable().id().equals(u.usuarioId());
        boolean abierto = d.cerradoEn() == null;
        Permitidas acciones = new Permitidas(responsable && u.tieneRol(Rol.ABOGADO) && abierto,
                responsable && u.tieneRol(Rol.ABOGADO) && abierto,
                u.tieneRol(Rol.ABOGADO) && abierto && (nivel == NivelAcceso.TITULAR || responsable));
        return new Detalle(d.id(), d.codigo(), d.clienteId(), d.clienteNombre(), d.modalidadId(), d.modalidadCodigo(),
                d.modalidadNombre(), d.esResidencia(), d.fase(), d.seguimiento(), d.responsable(), d.revisor(),
                d.venceEn(), d.venceMotivo(), d.vencido(), d.esDemostracion(), d.cerradoEn(), d.creadoEn(), d.revision(),
                nivel, d.formulario(), d.versionActual(), d.requisitos(), acciones);
    }

    // ===== EXP-04 =====

    public Admin reasignarResponsable(UsuarioSesion admin, UUID id, UUID nuevoResponsable, String motivo, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        Base e = expedientes.base(bufete, id).orElseThrow(ApiException::noEncontrado);
        if (motivo == null || motivo.isBlank()) {
            throw ApiException.invalido("MOTIVO_REQUERIDO", "Indique el motivo de la reasignación.",
                    List.of(new ApiException.Campo(CAMPO_MOTIVO, "Obligatorio")));
        }
        if (e.revision() != revision) {
            throw ApiException.conflictoRevision(e.revision());
        }
        if (e.cerrado()) {
            throw ApiException.conflicto(COD_CERRADO, MSG_CERRADO);
        }
        if (e.responsableId().equals(nuevoResponsable)) {
            throw ApiException.invalido("SIN_CAMBIO", "El abogado indicado ya es el responsable del expediente.");
        }
        Miembro m = miembros.buscar(bufete, nuevoResponsable).orElse(null);
        if (m == null || !m.activo() || !m.roles().contains(Rol.ABOGADO)) {
            // Nunca a un asistente (ni a otro rol): el responsable es un abogado activo del bufete (D02).
            throw ApiException.invalido("RESPONSABLE_NO_ABOGADO", "El responsable debe ser un abogado activo del bufete.",
                    List.of(new ApiException.Campo("responsableId", "Abogado activo requerido")));
        }
        if (nuevoResponsable.equals(e.revisorId())) {
            throw ApiException.conflicto("RESPONSABLE_ES_REVISOR",
                    "El abogado indicado es el revisor del caso; reasigne antes al revisor (independencia).");
        }
        expedientes.fijarMotivo(motivo.trim());
        int filas = expedientes.cambiarResponsable(bufete, id, nuevoResponsable, revision);
        expedientes.fijarMotivo("");
        if (filas == 0) {
            throw ApiException.conflictoRevision(
                    expedientes.base(bufete, id).orElseThrow(ApiException::noEncontrado).revision());
        }
        auditoria.registrarDe(admin, Acciones.RESPONSABLE_REASIGNADO, OBJ_EXPEDIENTE, id,
                Map.of("anterior", e.responsableId().toString(), "nuevo", nuevoResponsable.toString(),
                        CAMPO_MOTIVO, motivo.trim()));
        avisos.avisar(new Aviso(bufete, nuevoResponsable, TipoNotificacion.ASIGNACION, "Expediente asignado: " + e.codigo(),
                "Es el nuevo responsable del expediente " + e.codigo() + ".", OBJ_EXPEDIENTE, id,
                "RESPONSABLE:" + id + ":" + UUID.randomUUID()));
        return expedientes.buscarAdmin(bufete, id).orElseThrow(ApiException::noEncontrado);
    }

    // ===== EXP-05 =====

    public Detalle asignarRevisor(UsuarioSesion u, UUID id, UUID revisorId, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelExpediente(id);
        Base e = expedientes.base(bufete, id).orElseThrow(ApiException::noEncontrado);
        if (!u.usuarioId().equals(e.responsableId()) || !u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo el abogado responsable asigna el revisor del caso.");
        }
        if (e.cerrado()) {
            throw ApiException.conflicto(COD_CERRADO, MSG_CERRADO);
        }
        if (e.revision() != revision) {
            throw ApiException.conflictoRevision(e.revision());
        }
        Miembro m = miembros.buscar(bufete, revisorId).orElse(null);
        if (m == null || !m.activo() || !m.roles().contains(Rol.REVISOR)) {
            throw ApiException.invalido("REVISOR_INVALIDO", "El revisor debe ser un integrante activo con rol Revisor.",
                    List.of(new ApiException.Campo("revisorId", "Revisor activo requerido")));
        }
        if (revisorId.equals(e.responsableId()) || expedientes.esPreparador(bufete, id, revisorId)) {
            throw ApiException.invalido("REVISOR_NO_INDEPENDIENTE",
                    "El revisor no puede ser el responsable del caso ni haberlo preparado.",
                    List.of(new ApiException.Campo("revisorId", "Debe ser independiente")));
        }
        if (revisorId.equals(e.revisorId())) {
            throw ApiException.invalido("SIN_CAMBIO", "Ese integrante ya es el revisor del caso.");
        }
        expedientes.fijarMotivo("Asignación de revisor independiente");
        int filas = expedientes.asignarRevisor(bufete, id, revisorId, revision);
        expedientes.fijarMotivo("");
        if (filas == 0) {
            throw ApiException.conflictoRevision(
                    expedientes.base(bufete, id).orElseThrow(ApiException::noEncontrado).revision());
        }
        auditoria.registrarDe(u, Acciones.REVISOR_ASIGNADO, OBJ_EXPEDIENTE, id,
                Map.of("anterior", e.revisorId() == null ? "" : e.revisorId().toString(), "nuevo", revisorId.toString()));
        avisos.avisar(new Aviso(bufete, revisorId, TipoNotificacion.ASIGNACION, "Revisión asignada: " + e.codigo(),
                "Fue designado revisor independiente del expediente " + e.codigo() + ".", OBJ_EXPEDIENTE, id,
                "REVISOR:" + id + ":" + revisorId));
        return detalle(u, id);
    }

    // ===== EXP-06 =====

    /** Fija la fecha limite con motivo y revision; ambos nulos la limpian. */
    public Detalle registrarVencimiento(UsuarioSesion u, UUID id, LocalDate venceEn, String motivo, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelExpediente(id);
        Base e = expedientes.base(bufete, id).orElseThrow(ApiException::noEncontrado);
        if (!u.usuarioId().equals(e.responsableId()) || !u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo el abogado responsable registra el vencimiento del caso.");
        }
        if (e.cerrado()) {
            throw ApiException.conflicto(COD_CERRADO, MSG_CERRADO);
        }
        if (e.revision() != revision) {
            throw ApiException.conflictoRevision(e.revision());
        }
        String razon = motivo == null || motivo.isBlank() ? null : motivo.trim();
        if ((venceEn == null) != (razon == null)) {
            throw ApiException.invalido("VALIDACION", "Indique la fecha límite y su motivo (o ninguno para limpiarla).",
                    List.of(new ApiException.Campo(venceEn == null ? C_VENCE_EN : CAMPO_MOTIVO, "Obligatorio")));
        }
        if (venceEn != null && venceEn.isBefore(LocalDate.now(PANAMA))) {
            throw ApiException.invalido("FECHA_PASADA", "La fecha límite no puede estar en el pasado.",
                    List.of(new ApiException.Campo(C_VENCE_EN, "Debe ser hoy o posterior")));
        }
        if (expedientes.fijarVencimiento(bufete, id, venceEn, razon, revision) == 0) {
            throw ApiException.conflictoRevision(
                    expedientes.base(bufete, id).orElseThrow(ApiException::noEncontrado).revision());
        }
        auditoria.registrarDe(u, Acciones.VENCIMIENTO_REGISTRADO, OBJ_EXPEDIENTE, id,
                Map.of(C_VENCE_EN, venceEn == null ? "" : venceEn.toString(), "limpiado", venceEn == null,
                        CAMPO_REVISION, revision + 1));
        return detalle(u, id);
    }

    // ===== EXP-09 / EXP-11 / EXP-08 =====

    @Transactional(readOnly = true)
    public List<AsignacionVista> asignaciones(UsuarioSesion u, UUID id) {
        autorizacion.nivelExpediente(id);
        return expedientes.historialAsignaciones(autorizacion.bufeteDeSesion(), id);
    }

    /** EXP-11: vencimientos (y, desde F8, citas) en un rango; ambos extremos INCLUSIVOS. */
    @Transactional(readOnly = true)
    public Pagina<AgendaItem> agenda(UsuarioSesion u, LocalDate desde, LocalDate hasta, int pagina, int tamano) {
        UUID bufete = autorizacion.bufeteDeSesion();
        exigirRolDeTrabajo(u);
        if (desde != null && hasta != null && hasta.isBefore(desde)) {
            throw ApiException.invalido("VALIDACION", "El rango de fechas no es válido.",
                    List.of(new ApiException.Campo("hasta", "Debe ser igual o posterior a 'desde'")));
        }
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        return new Pagina<>(expedientes.agenda(bufete, desde, hasta, p, t), p, t,
                expedientes.contarAgenda(bufete, desde, hasta));
    }


    /** EXP-08 (HU-029): citas futuras registradas en el seguimiento SNM, de los casos autorizados, en orden cronologico. */
    @Transactional(readOnly = true)
    public Pagina<AgendaItem> citas(UsuarioSesion u, int pagina, int tamano) {
        UUID bufete = autorizacion.bufeteDeSesion();
        exigirRolDeTrabajo(u);
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        return new Pagina<>(expedientes.citas(bufete, p, t), p, t, expedientes.contarCitas(bufete));
    }

    /** El administrador y el auditor no consultan expedientes por rol (G-16): usan las vistas minimizadas. */
    private static void exigirRolDeTrabajo(UsuarioSesion u) {
        if (!u.tieneRol(Rol.ABOGADO) && !u.tieneRol(Rol.ASISTENTE) && !u.tieneRol(Rol.REVISOR)) {
            throw ApiException.prohibido("Su rol no consulta expedientes; use las vistas minimizadas del bufete.");
        }
    }

    // ===== administrador (minimizado) =====

    @Transactional(readOnly = true)
    public Pagina<Admin> listarAdmin(UUID responsableId, UUID clienteId, int pagina, int tamano) {
        UUID bufete = autorizacion.bufeteDeSesion();
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        return new Pagina<>(expedientes.listarAdmin(bufete, responsableId, clienteId, p, t), p, t,
                expedientes.contarAdmin(bufete, responsableId, clienteId));
    }

    /** Casos que el integrante tiene a su cargo como responsable (EQP-14). */
    @Transactional(readOnly = true)
    public List<Admin> expedientesDeResponsable(UUID bufeteId, UUID miembroId) {
        return expedientes.expedientesDeResponsable(bufeteId, miembroId);
    }
}
