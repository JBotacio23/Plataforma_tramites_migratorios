package pa.tramites.portal.poder.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.clientes.app.ClienteRepositorio;
import pa.tramites.portal.clientes.dominio.ClienteEstado;
import pa.tramites.portal.clientes.dominio.FichaCliente;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.equipo.dominio.Miembro;
import pa.tramites.portal.notificaciones.app.NotificacionService;
import pa.tramites.portal.notificaciones.dominio.Aviso;
import pa.tramites.portal.notificaciones.dominio.TipoNotificacion;
import pa.tramites.portal.poder.app.PoderRepositorio.Fila;
import pa.tramites.portal.poder.dominio.EstadoRepresentacion;
import pa.tramites.portal.poder.dominio.Facultad;
import pa.tramites.portal.poder.dominio.PoderVistas.AccionesPoder;
import pa.tramites.portal.poder.dominio.PoderVistas.Decision;
import pa.tramites.portal.poder.dominio.PoderVistas.Poder;
import pa.tramites.portal.poder.dominio.TipoDecision;
import pa.tramites.portal.poder.dominio.Vigencia;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.Nivel;
import pa.tramites.portal.seguridad.NivelAcceso;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Poder del cliente (POD-01, 03..07; HU-033, 035..039, 042; reglas D03, D04, D05). Un poder se registra EN_REVISION y
 * solo un revisor INDEPENDIENTE (no el abogado representado ni quien lo registro) lo aprueba o rechaza (con motivo);
 * se puede revocar sin borrar actuaciones previas. "Vencido" se calcula por fecha. Un poder pendiente, vencido o
 * revocado NO impide preparar el borrador, solo actuar (ver {@link PermisoActuar}).
 */
@Service
@Transactional
public class PoderService {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String OBJ_PODER = "PODER";
    private static final String C_MOTIVO = "motivo";
    private static final String C_PODER = "poderId";
    private static final String C_CLIENTE = "clienteId";
    private static final int MAX_ALCANCE = 300;
    private static final int MAX_REFERENCIA = 200;
    private static final int MAX_MOTIVO = 500;

    /** Datos de un poder a registrar. */
    public record NuevoPoder(UUID abogadoId, String alcance, List<String> facultades, LocalDate desde, LocalDate hasta,
                             String referenciaDocumental) { }

    private final PoderRepositorio repo;
    private final ClienteRepositorio clientes;
    private final MiembroRepositorio miembros;
    private final AutorizacionRecurso autorizacion;
    private final AuditoriaService auditoria;
    private final NotificacionService avisos;
    private final ObjectMapper mapper;

    public PoderService(PoderRepositorio repo, ClienteRepositorio clientes, MiembroRepositorio miembros,
                        AutorizacionRecurso autorizacion, AuditoriaService auditoria, NotificacionService avisos,
                        ObjectMapper mapper) {
        this.repo = repo;
        this.clientes = clientes;
        this.miembros = miembros;
        this.autorizacion = autorizacion;
        this.auditoria = auditoria;
        this.avisos = avisos;
        this.mapper = mapper;
    }

    // ===== POD-01 =====

    public Poder registrar(UsuarioSesion u, UUID clienteId, NuevoPoder datos) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelCliente(clienteId);
        FichaCliente cliente = clientes.buscar(bufete, clienteId).orElseThrow(ApiException::noEncontrado);
        UUID abogadoId = datos.abogadoId() == null ? cliente.titularId() : datos.abogadoId();
        exigirPuedeRegistrar(u, nivel, abogadoId);
        if (cliente.estado() == ClienteEstado.ARCHIVADO) {
            throw ApiException.conflicto("CLIENTE_ARCHIVADO", "El cliente está archivado; reactívelo para registrar un poder.");
        }
        Miembro abogado = miembros.buscar(bufete, abogadoId).orElse(null);
        if (abogado == null || !abogado.activo() || !abogado.roles().contains(Rol.ABOGADO)) {
            throw ApiException.invalido("ABOGADO_PODER_INVALIDO", "El poder se otorga a un abogado activo del bufete.",
                    List.of(new ApiException.Campo("abogadoId", "Abogado activo requerido")));
        }
        LocalDate hoy = LocalDate.now(PANAMA);
        LocalDate desde = datos.desde() == null ? hoy : datos.desde();
        validarVigencia(desde, datos.hasta(), hoy);
        String alcance = texto(datos.alcance(), "alcance", MAX_ALCANCE, true);
        String referencia = texto(datos.referenciaDocumental(), "referenciaDocumental", MAX_REFERENCIA, false);
        List<String> facultades = facultades(datos.facultades());
        UUID id = UUID.randomUUID();
        // Registrar un poder NO crea ninguna asignacion ni delegacion (D03): son tablas y reglas distintas.
        repo.insertar(new PoderRepositorio.Nuevo(id, bufete, clienteId, abogadoId, alcance, facultades, desde,
                datos.hasta(), referencia, u.usuarioId()));
        auditoria.registrarDe(u, Acciones.PODER_REGISTRADO, OBJ_PODER, id,
                Map.of(C_CLIENTE, clienteId.toString(), "abogadoId", abogadoId.toString(), "facultades", facultades,
                        "desde", desde.toString(), "hasta", datos.hasta() == null ? "" : datos.hasta().toString()));
        notificarRevisores(bufete, id, abogadoId, u.usuarioId());
        return construir(u, repo.buscar(bufete, id).orElseThrow(ApiException::noEncontrado), true);
    }

    // ===== POD-03 / POD-04 =====

    @Transactional(readOnly = true)
    public List<Poder> deCliente(UsuarioSesion u, UUID clienteId) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelCliente(clienteId);
        return repo.deCliente(bufete, clienteId).stream().map(f -> construir(u, f, false, nivel)).toList();
    }

    @Transactional(readOnly = true)
    public Poder detalle(UsuarioSesion u, UUID id) {
        UUID bufete = autorizacion.bufeteDeSesion();
        Fila fila = repo.visible(bufete, id).orElseThrow(ApiException::noEncontrado);
        return construir(u, fila, true);
    }

    // ===== POD-05 =====

    @Transactional(readOnly = true)
    public List<Poder> pendientes(UsuarioSesion u) {
        UUID bufete = autorizacion.bufeteDeSesion();
        exigirRevisor(u);
        return repo.pendientes(bufete).stream().map(f -> construir(u, f, false, null)).toList();
    }

    // ===== POD-06 =====

    /** Aprobar o rechazar (motivo obligatorio). {@code aprobar=false} rechaza. */
    public Poder decidir(UsuarioSesion u, UUID id, boolean aprobar, String motivo, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        exigirRevisor(u);
        Fila p = repo.visible(bufete, id).orElseThrow(ApiException::noEncontrado);
        if (u.usuarioId().equals(p.abogadoId()) || u.usuarioId().equals(p.registradaPorId())) {
            // D05: tambien en el servidor, aunque la interfaz oculte el boton.
            throw new ApiException(HttpStatus.FORBIDDEN, "AUTOAPROBACION_PROHIBIDA",
                    "No puede decidir sobre un poder que usted registró o en el que es el abogado representado.");
        }
        if (p.estado() != EstadoRepresentacion.EN_REVISION) {
            throw ApiException.conflicto("PODER_NO_PENDIENTE", "El poder ya no está pendiente de revisión.");
        }
        if (p.revision() != revision) {
            throw ApiException.conflictoRevision(p.revision());
        }
        String razon = motivo == null || motivo.isBlank() ? null : texto(motivo, C_MOTIVO, MAX_MOTIVO, true);
        String evidencia = null;
        if (aprobar) {
            evidencia = exigirSoporteAprobable(bufete, p);
        } else if (razon == null) {
            throw ApiException.invalido("MOTIVO_REQUERIDO", "Rechazar un poder exige un motivo.",
                    List.of(new ApiException.Campo(C_MOTIVO, "Obligatorio")));
        }
        TipoDecision decision = aprobar ? TipoDecision.APROBADO : TipoDecision.RECHAZADO;
        repo.insertarDecision(bufete, id, u.usuarioId(), decision.name(), razon, evidencia);
        EstadoRepresentacion nuevo = aprobar ? EstadoRepresentacion.APROBADA : EstadoRepresentacion.RECHAZADA;
        if (repo.cambiarEstado(bufete, id, nuevo, revision) == 0) {
            throw ApiException.conflictoRevision(repo.buscar(bufete, id).orElseThrow(ApiException::noEncontrado).revision());
        }
        auditoria.registrarDe(u, aprobar ? Acciones.PODER_APROBADO : Acciones.PODER_RECHAZADO, OBJ_PODER, id,
                Map.of(C_CLIENTE, p.clienteId().toString(), "decision", decision.name()));
        avisarDecision(bufete, p, aprobar ? "aprobado" : "rechazado");
        return construir(u, repo.visible(bufete, id).orElseThrow(ApiException::noEncontrado), true);
    }

    // ===== POD-07 =====

    public Poder revocar(UsuarioSesion u, UUID id, String motivo, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        boolean admin = autorizacion.nivel(Permiso.ASIGNAR_TITULAR_RESPONSABLE) == Nivel.P;
        Fila p = (admin ? repo.buscar(bufete, id) : repo.visible(bufete, id)).orElseThrow(ApiException::noEncontrado);
        if (!admin && !puedeRevocar(u, p)) {
            throw ApiException.prohibido("Solo el abogado titular, el abogado representado o el administrador revocan un poder.");
        }
        if (motivo == null || motivo.isBlank()) {
            throw ApiException.invalido("MOTIVO_REQUERIDO", "Revocar un poder exige un motivo.",
                    List.of(new ApiException.Campo(C_MOTIVO, "Obligatorio")));
        }
        if (p.estado() != EstadoRepresentacion.APROBADA) {
            throw ApiException.conflicto("PODER_NO_REVOCABLE", "Solo se revoca un poder aprobado.");
        }
        if (p.revision() != revision) {
            throw ApiException.conflictoRevision(p.revision());
        }
        String razon = texto(motivo, C_MOTIVO, MAX_MOTIVO, true);
        // La revocacion corta hacia adelante: no borra ni modifica actuaciones previas (HU-038).
        repo.insertarDecision(bufete, id, u.usuarioId(), TipoDecision.REVOCADO.name(), razon, null);
        if (repo.revocar(bufete, id, u.usuarioId(), razon, revision) == 0) {
            throw ApiException.conflictoRevision(repo.buscar(bufete, id).orElseThrow(ApiException::noEncontrado).revision());
        }
        auditoria.registrarDe(u, Acciones.PODER_REVOCADO, OBJ_PODER, id, Map.of(C_CLIENTE, p.clienteId().toString()));
        avisarDecision(bufete, p, "revocado");
        Fila nueva = repo.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
        return construir(u, nueva, true, null);
    }

    // ===== internos =====

    private void exigirPuedeRegistrar(UsuarioSesion u, NivelAcceso nivel, UUID abogadoId) {
        boolean titularODelegado = nivel == NivelAcceso.TITULAR || nivel == NivelAcceso.DELEGADO;
        boolean responsableParaSi = nivel == NivelAcceso.RESPONSABLE && u.tieneRol(Rol.ABOGADO)
                && u.usuarioId().equals(abogadoId);
        if (!titularODelegado && !responsableParaSi) {
            throw ApiException.prohibido("Su relación con el cliente no permite registrar un poder.");
        }
    }

    private static void exigirRevisor(UsuarioSesion u) {
        if (!u.tieneRol(Rol.REVISOR)) {
            throw ApiException.prohibido("Solo un revisor decide sobre los poderes.");
        }
    }

    private boolean puedeRevocar(UsuarioSesion u, Fila p) {
        if (u.usuarioId().equals(p.abogadoId())) {
            return true;
        }
        return u.tieneRol(Rol.ABOGADO)
                && autorizacion.nivelClienteSiExiste(p.clienteId()).filter(n -> n == NivelAcceso.TITULAR).isPresent();
    }

    private static void validarVigencia(LocalDate desde, LocalDate hasta, LocalDate hoy) {
        if (hasta != null && hasta.isBefore(desde)) {
            throw ApiException.invalido("VIGENCIA_INVALIDA", "La fecha final no puede ser anterior a la inicial.",
                    List.of(new ApiException.Campo("hasta", "Debe ser igual o posterior a 'desde'")));
        }
        if (hasta != null && hasta.isBefore(hoy)) {
            throw ApiException.invalido("VIGENCIA_PASADA", "No se registra un poder que ya está vencido.",
                    List.of(new ApiException.Campo("hasta", "Debe ser hoy o posterior")));
        }
    }

    private static String texto(String valor, String campo, int maximo, boolean obligatorio) {
        String t = valor == null ? "" : valor.trim();
        if (t.isEmpty() && obligatorio) {
            throw ApiException.invalido("VALIDACION", "Revise los campos indicados.",
                    List.of(new ApiException.Campo(campo, "Obligatorio")));
        }
        if (t.length() > maximo) {
            throw ApiException.invalido("VALIDACION", "Revise los campos indicados.",
                    List.of(new ApiException.Campo(campo, "Máximo " + maximo + " caracteres")));
        }
        return t.isEmpty() ? null : t;
    }

    private static List<String> facultades(List<String> pedidas) {
        if (pedidas == null || pedidas.isEmpty()) {
            throw ApiException.invalido("VALIDACION", "Indique al menos una facultad.",
                    List.of(new ApiException.Campo("facultades", "Obligatorio")));
        }
        Set<String> unicas = new LinkedHashSet<>();
        for (String f : pedidas) {
            try {
                unicas.add(Facultad.valueOf(f == null ? "" : f.trim()).name());
            } catch (IllegalArgumentException e) {
                throw ApiException.invalido("VALIDACION", "Hay una facultad que no existe en el catálogo.",
                        List.of(new ApiException.Campo("facultades", "Facultad no válida")));
            }
        }
        return new ArrayList<>(unicas);
    }

    /** Aprobar exige soporte real (documento disponible o referencia documental) y vigencia; no basta una casilla. */
    private String exigirSoporteAprobable(UUID bufete, Fila p) {
        if (p.hasta() != null && p.hasta().isBefore(LocalDate.now(PANAMA))) {
            throw ApiException.invalido("PODER_VENCIDO", "No se aprueba un poder que ya está vencido.");
        }
        if (p.documentoId() == null && (p.referenciaDocumental() == null || p.referenciaDocumental().isBlank())) {
            throw ApiException.invalido("PODER_SIN_SOPORTE",
                    "Adjunte el documento del poder o indique su referencia documental antes de aprobarlo.");
        }
        Map<String, Object> evidencia = new LinkedHashMap<>();
        if (p.documentoId() != null) {
            PoderRepositorio.Soporte soporte = repo.soporte(bufete, p.documentoId()).orElseThrow(ApiException::noEncontrado);
            if (!"DISPONIBLE".equals(soporte.estadoSeguridad())) {
                throw ApiException.conflicto("DOCUMENTO_NO_DISPONIBLE",
                        "El documento del poder aún no está disponible (cuarentena o rechazado).");
            }
            evidencia.put("documentoId", p.documentoId().toString());
            evidencia.put("sha256", soporte.sha256Hex());
        }
        if (p.referenciaDocumental() != null) {
            evidencia.put("referenciaDocumental", p.referenciaDocumental());
        }
        try {
            return mapper.writeValueAsString(evidencia);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Evidencia no serializable", e);
        }
    }

    private void notificarRevisores(UUID bufete, UUID poderId, UUID abogadoId, UUID registradorId) {
        for (MiembroRepositorio.Candidato revisor : miembros.selector(bufete, Rol.REVISOR, false)) {
            if (!revisor.id().equals(abogadoId) && !revisor.id().equals(registradorId)) {
                avisos.avisar(new Aviso(bufete, revisor.id(), TipoNotificacion.PODER_PENDIENTE, "Poder por revisar",
                        "Hay un poder pendiente de su revisión.", OBJ_PODER, poderId, "PODER:" + poderId + ":" + revisor.id()));
            }
        }
    }

    private void avisarDecision(UUID bufete, Fila p, String verbo) {
        Set<UUID> destinos = new LinkedHashSet<>(List.of(p.registradaPorId(), p.abogadoId()));
        for (UUID destino : destinos) {
            avisos.avisar(new Aviso(bufete, destino, TipoNotificacion.DECISION_REVISION, "Poder " + verbo,
                    "El poder del cliente " + p.clienteNombre() + " fue " + verbo + ".", OBJ_PODER, p.id(),
                    "PODER-DECISION:" + p.id() + ":" + verbo + ":" + destino));
        }
    }

    // ===== construccion de la vista =====

    private Poder construir(UsuarioSesion u, Fila f, boolean conDecisiones) {
        NivelAcceso nivel = autorizacion.nivelClienteSiExiste(f.clienteId()).orElse(null);
        return construir(u, f, conDecisiones, nivel);
    }

    private Poder construir(UsuarioSesion u, Fila f, boolean conDecisiones, NivelAcceso nivel) {
        UUID bufete = autorizacion.bufeteDeSesion();
        LocalDate hoy = LocalDate.now(PANAMA);
        boolean registrador = u.usuarioId().equals(f.registradaPorId());
        boolean representado = u.usuarioId().equals(f.abogadoId());
        boolean fichaCompleta = nivel != null && nivel.fichaCompleta();
        boolean puedeVerSoporte = fichaCompleta || registrador || representado || u.tieneRol(Rol.REVISOR);
        boolean pendiente = f.estado() == EstadoRepresentacion.EN_REVISION;
        boolean independiente = !registrador && !representado;
        boolean admin = autorizacion.nivel(Permiso.ASIGNAR_TITULAR_RESPONSABLE) == Nivel.P;
        AccionesPoder acciones = new AccionesPoder(pendiente && independiente && u.tieneRol(Rol.REVISOR),
                f.estado() == EstadoRepresentacion.APROBADA && (admin || representado || (fichaCompleta
                        && nivel == NivelAcceso.TITULAR && u.tieneRol(Rol.ABOGADO))),
                pendiente && (registrador || fichaCompleta) && autorizacion.puede(Permiso.REGISTRAR_PODER));
        List<Decision> decisiones = conDecisiones ? repo.decisiones(bufete, f.id()) : null;
        return new Poder(f.id(), f.clienteId(), f.clienteNombre(), f.abogadoId(), f.abogadoNombre(), f.alcance(),
                f.facultades(), f.desde(), f.hasta(), f.estado(), vigencia(f, hoy), f.documentoId() != null,
                puedeVerSoporte ? f.documentoId() : null, f.referenciaDocumental(), f.registradaPorId(),
                f.registradaPorNombre(), f.registradaEn(), f.revocadaEn(), f.motivoRevocacion(), f.revision(), decisiones,
                acciones);
    }

    /** Vigencia calculada: solo un poder APROBADA puede estar VIGENTE, VENCIDO o NO_INICIADO. */
    public static Vigencia vigencia(Fila f, LocalDate hoy) {
        if (f.estado() != EstadoRepresentacion.APROBADA) {
            return Vigencia.NO_APLICA;
        }
        if (f.desde().isAfter(hoy)) {
            return Vigencia.NO_INICIADO;
        }
        return f.hasta() != null && f.hasta().isBefore(hoy) ? Vigencia.VENCIDO : Vigencia.VIGENTE;
    }
}
