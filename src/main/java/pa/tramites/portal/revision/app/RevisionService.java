package pa.tramites.portal.revision.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.IdempotenciaService;
import pa.tramites.portal.comun.IdempotenciaService.Resultado;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.documentos.app.AdjuntoRepositorio;
import pa.tramites.portal.documentos.app.AdjuntoRepositorio.AdjuntoCtx;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.AdjuntoVista;
import pa.tramites.portal.documentos.dominio.EstadoAdjunto;
import pa.tramites.portal.documentos.dominio.EstadoSeguridad;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.equipo.dominio.Miembro;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Persona;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.expedientes.dominio.TipoHito;
import pa.tramites.portal.formularios.app.FormularioRepositorio;
import pa.tramites.portal.formularios.app.FormularioRepositorio.VersionTrabajo;
import pa.tramites.portal.formularios.app.FormularioService;
import pa.tramites.portal.formularios.dominio.FormularioVistas.Faltante;
import pa.tramites.portal.notificaciones.app.NotificacionService;
import pa.tramites.portal.notificaciones.dominio.Aviso;
import pa.tramites.portal.notificaciones.dominio.TipoNotificacion;
import pa.tramites.portal.revision.app.RevisionRepositorio.BaseRevision;
import pa.tramites.portal.revision.dominio.ContenidoCongelado;
import pa.tramites.portal.revision.dominio.PreflightEvaluador;
import pa.tramites.portal.revision.dominio.PreflightEvaluador.Bloqueo;
import pa.tramites.portal.revision.dominio.RevisionVistas.BandejaItem;
import pa.tramites.portal.revision.dominio.RevisionVistas.DecisionDocumento;
import pa.tramites.portal.revision.dominio.RevisionVistas.DecisionVista;
import pa.tramites.portal.revision.dominio.RevisionVistas.Independencia;
import pa.tramites.portal.revision.dominio.RevisionVistas.Preflight;
import pa.tramites.portal.revision.dominio.RevisionVistas.Remision;
import pa.tramites.portal.revision.dominio.RevisionVistas.ResultadoExpediente;
import pa.tramites.portal.revision.dominio.TipoDecisionRevision;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;
import pa.tramites.portal.verificaciones.app.VerificacionService;

/**
 * Revision interna independiente (REV-01..07, 09; HU-092..097, 099, 100; D05, D06, G-22). Remitir CONGELA el contenido
 * (huella SHA-256) y no comunica nada al SNM. Solo decide el revisor asignado, que no es el responsable ni un preparador
 * de la version: se verifica aqui (403 AUTOAPROBACION_PROHIBIDA aunque la interfaz oculte el boton) y en el trigger de
 * BD. Aprobar exige el preflight limpio: documentos aceptados y vigentes, comprobaciones definitivas, vigentes y
 * actuales. Las escrituras criticas son idempotentes y toman la revision del expediente (HU-031, HU-100).
 */
@Service
@Transactional
public class RevisionService {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String OBJ_EXPEDIENTE = "EXPEDIENTE";
    private static final String OBJ_ADJUNTO = "ADJUNTO";
    private static final String C_MOTIVO = "motivo";
    private static final int MAX_MOTIVO = 500;

    private final RevisionRepositorio repo;
    private final AutorizacionRecurso autorizacion;
    private final AdjuntoRepositorio adjuntos;
    private final FormularioRepositorio formularioRepo;
    private final FormularioService formularios;
    private final VerificacionService verificaciones;
    private final MiembroRepositorio miembros;
    private final IdempotenciaService idempotencia;
    private final AuditoriaService auditoria;
    private final NotificacionService avisos;
    private final ObjectMapper mapper;

    public RevisionService(RevisionRepositorio repo, AutorizacionRecurso autorizacion, AdjuntoRepositorio adjuntos,
                           FormularioRepositorio formularioRepo, FormularioService formularios,
                           VerificacionService verificaciones, MiembroRepositorio miembros, IdempotenciaService idempotencia,
                           AuditoriaService auditoria, NotificacionService avisos, ObjectMapper mapper) {
        this.repo = repo;
        this.autorizacion = autorizacion;
        this.adjuntos = adjuntos;
        this.formularioRepo = formularioRepo;
        this.formularios = formularios;
        this.verificaciones = verificaciones;
        this.miembros = miembros;
        this.idempotencia = idempotencia;
        this.auditoria = auditoria;
        this.avisos = avisos;
        this.mapper = mapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    // ===== REV-01 =====

    /** Remite la version en BORRADOR a revision: verifica lo requerido, congela el contenido y avisa al revisor. */
    public Resultado<Remision> remitir(UsuarioSesion u, UUID expedienteId, int revision, String clave) {
        String ruta = "POST /expedientes/" + expedienteId + "/remitir";
        return idempotencia.ejecutar(u.usuarioId(), clave, ruta, Map.of("revision", revision), Remision.class,
                () -> remitirInterno(u, expedienteId, revision));
    }

    private Remision remitirInterno(UsuarioSesion u, UUID expedienteId, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelExpediente(expedienteId);
        autorizacion.exigir(Permiso.REMITIR_REVISION);
        BaseRevision b = repo.base(bufete, expedienteId, true).orElseThrow(ApiException::noEncontrado);
        if (!u.usuarioId().equals(b.responsableId()) || !u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo el abogado responsable remite el caso a revisión.");
        }
        if (b.cerrado()) {
            throw ApiException.conflicto("EXPEDIENTE_CERRADO", "El expediente está cerrado.");
        }
        if (b.versionEstado() != EstadoVersion.BORRADOR) {
            throw ApiException.conflicto("VERSION_NO_EDITABLE", "La versión ya fue remitida; para corregir se abre una subsanación.");
        }
        if (b.versionRevision() != revision) {
            throw ApiException.conflictoRevision(b.versionRevision());
        }
        if (b.revisorId() == null) {
            throw ApiException.invalido("REVISOR_NO_ASIGNADO", "Asigne un revisor independiente antes de remitir el caso.");
        }
        List<Faltante> faltantes = formularios.faltantes(u, expedienteId);
        if (!faltantes.isEmpty()) {
            throw ApiException.invalido("REMISION_INCOMPLETA", "Faltan datos obligatorios para remitir a revisión: "
                    + faltantes.stream().limit(6).map(f -> f.etiqueta() + " (" + f.tipo() + ")").collect(java.util.stream.Collectors.joining(", ")) + ".",
                    faltantes.stream().map(f -> new ApiException.Campo(f.clave(), f.etiqueta() + " (" + f.tipo() + ")")).toList())
                    .con("faltantes", faltantes);
        }
        VersionTrabajo v = formularioRepo.versionActual(bufete, expedienteId).orElseThrow(ApiException::noEncontrado);
        byte[] hash = ContenidoCongelado.hash(canonico(v.datosJson()), repo.lineasAdjuntos(bufete, b.versionId()),
                repo.lineasComprobaciones(bufete, b.versionId()));
        if (repo.remitirVersion(bufete, b.versionId(), hash, u.usuarioId(), revision) == 0) {
            throw ApiException.conflictoRevision(repo.base(bufete, expedienteId, false).orElseThrow(ApiException::noEncontrado)
                    .versionRevision());
        }
        Fase fase = b.seguimiento() == Seguimiento.NO_PRESENTADO ? Fase.EN_REVISION_INTERNA : b.fase();
        if (repo.fijarFase(bufete, expedienteId, fase, b.revision()) == 0) {
            throw ApiException.conflictoRevision(repo.base(bufete, expedienteId, false).orElseThrow(ApiException::noEncontrado).revision());
        }
        repo.hito(bufete, expedienteId, b.versionId(), TipoHito.REMISION);
        avisos.avisar(new Aviso(bufete, b.revisorId(), TipoNotificacion.REVISION_SOLICITADA, "Revisión solicitada: " + b.codigo(),
                "El expediente " + b.codigo() + " fue remitido a su revisión independiente.", OBJ_EXPEDIENTE, expedienteId,
                "REMISION:" + b.versionId()));
        auditoria.registrarDe(u, Acciones.EXPEDIENTE_REMITIDO, OBJ_EXPEDIENTE, expedienteId,
                Map.of("version", b.versionNumero(), "contenidoHash", ContenidoCongelado.hex(hash)));
        Preflight pf = calcular(u, bufete, expedienteId, b.versionId(), b.versionNumero(), EstadoVersion.REMITIDA, b, Set.of());
        List<Bloqueo> advertencias = new ArrayList<>(pf.bloqueos());
        advertencias.addAll(pf.advertencias());
        BaseRevision despues = repo.base(bufete, expedienteId, false).orElseThrow(ApiException::noEncontrado);
        return new Remision(expedienteId, b.codigo(), b.versionId(), b.versionNumero(), despues.versionEstado(),
                ContenidoCongelado.hex(hash), OffsetDateTime.now(), persona(bufete, b.revisorId()), despues.fase(),
                despues.revision(), advertencias.stream().filter(a -> !a.codigo().startsWith("DOCUMENTO_PENDIENTE")).toList());
    }

    // ===== REV-02 =====

    @Transactional(readOnly = true)
    public Pagina<BandejaItem> bandeja(UsuarioSesion u, int pagina, int tamano) {
        UUID bufete = autorizacion.bufeteDeSesion();
        if (!u.tieneRol(Rol.REVISOR)) {
            throw ApiException.prohibido("Solo un revisor consulta la bandeja de revisión.");
        }
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        return new Pagina<>(repo.bandeja(bufete, p, t), p, t, repo.contarBandeja(bufete));
    }

    // ===== REV-03 / REV-04 =====

    public DecisionDocumento aceptar(UsuarioSesion u, String adjuntoId) {
        UUID bufete = autorizacion.bufeteDeSesion();
        AdjuntoCtx a = adjuntoVisible(bufete, adjuntoId);
        BaseRevision b = baseParaDecidir(u, bufete, a);
        AdjuntoVista adj = a.adjunto();
        if (adj.estado() != EstadoAdjunto.EN_REVISION) {
            throw ApiException.conflicto(adj.estado() == EstadoAdjunto.VENCIDO ? "ADJUNTO_VENCIDO" : "ADJUNTO_NO_PENDIENTE",
                    adj.estado() == EstadoAdjunto.VENCIDO ? "El documento está vencido: no se acepta."
                            : "El documento ya no está pendiente de revisión.");
        }
        if (adj.vencido() && a.exigeVigencia()) {
            throw ApiException.conflicto("ADJUNTO_VENCIDO", "El documento está vencido: no se acepta (HU-068).");
        }
        if (adj.estadoSeguridad() != EstadoSeguridad.DISPONIBLE) {
            throw ApiException.conflicto("DOCUMENTO_NO_DISPONIBLE", "El documento no está disponible (cuarentena o rechazado).");
        }
        UUID decision = repo.insertarDecision(bufete, b.expedienteId(), b.versionId(), TipoDecisionRevision.ACEPTAR_DOCUMENTO,
                adj.requisitoId(), adj.id(), u.usuarioId(), null, HexFormat.of().parseHex(adj.sha256()));
        repo.revisarAdjunto(bufete, adj.id(), EstadoAdjunto.ACEPTADO, u.usuarioId(), null);
        auditoria.registrarDe(u, Acciones.DOCUMENTO_ACEPTADO, OBJ_ADJUNTO, adj.id(),
                Map.of("expedienteId", b.expedienteId().toString(), "requisito", adj.requisitoCodigo()));
        return decisionDocumento(bufete, decision, TipoDecisionRevision.ACEPTAR_DOCUMENTO, adj, EstadoAdjunto.ACEPTADO, null);
    }

    public DecisionDocumento observar(UsuarioSesion u, String adjuntoId, String motivo) {
        UUID bufete = autorizacion.bufeteDeSesion();
        AdjuntoCtx a = adjuntoVisible(bufete, adjuntoId);
        String razon = motivoObligatorio(motivo);
        BaseRevision b = baseParaDecidir(u, bufete, a);
        AdjuntoVista adj = a.adjunto();
        if (adj.estado() != EstadoAdjunto.EN_REVISION) {
            throw ApiException.conflicto("ADJUNTO_NO_PENDIENTE", "Solo se observa un documento pendiente de revisión.");
        }
        UUID decision = repo.insertarDecision(bufete, b.expedienteId(), b.versionId(), TipoDecisionRevision.OBSERVAR_DOCUMENTO,
                adj.requisitoId(), adj.id(), u.usuarioId(), razon, HexFormat.of().parseHex(adj.sha256()));
        repo.revisarAdjunto(bufete, adj.id(), EstadoAdjunto.OBSERVADO, u.usuarioId(), razon);
        auditoria.registrarDe(u, Acciones.DOCUMENTO_OBSERVADO, OBJ_ADJUNTO, adj.id(),
                Map.of("expedienteId", b.expedienteId().toString(), "requisito", adj.requisitoCodigo()));
        return decisionDocumento(bufete, decision, TipoDecisionRevision.OBSERVAR_DOCUMENTO, adj, EstadoAdjunto.OBSERVADO, razon);
    }

    // ===== REV-05 =====

    @Transactional(readOnly = true)
    public Preflight preflight(UsuarioSesion u, UUID expedienteId) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelExpediente(expedienteId);
        BaseRevision b = repo.base(bufete, expedienteId, false).orElseThrow(ApiException::noEncontrado);
        return calcular(u, bufete, expedienteId, b.versionId(), b.versionNumero(), b.versionEstado(), b,
                repo.preparadores(bufete, b.versionId()));
    }

    // ===== REV-06 =====

    public Resultado<ResultadoExpediente> aprobar(UsuarioSesion u, UUID expedienteId, int revision, String clave) {
        String ruta = "POST /expedientes/" + expedienteId + "/aprobar";
        return idempotencia.ejecutar(u.usuarioId(), clave, ruta, Map.of("revision", revision), ResultadoExpediente.class,
                () -> aprobarInterno(u, expedienteId, revision));
    }

    private ResultadoExpediente aprobarInterno(UsuarioSesion u, UUID expedienteId, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelExpediente(expedienteId);
        autorizacion.exigir(Permiso.REVISAR_APROBAR);
        BaseRevision b = repo.base(bufete, expedienteId, true).orElseThrow(ApiException::noEncontrado);
        Set<UUID> preparadores = repo.preparadores(bufete, b.versionId());
        exigirIndependiente(u, b, preparadores);
        exigirRemitida(b);
        if (b.revision() != revision) {
            throw ApiException.conflictoRevision(b.revision());
        }
        Preflight pf = calcular(u, bufete, expedienteId, b.versionId(), b.versionNumero(), b.versionEstado(), b, preparadores);
        if (!pf.bloqueos().isEmpty()) {
            throw ApiException.conflicto("APROBACION_BLOQUEADA",
                    "No se puede aprobar: " + pf.bloqueos().size() + " pendiente(s) en la revisión.")
                    .con("bloqueos", pf.bloqueos());
        }
        boolean demostracion = b.bufeteDemostracion()
                && pf.advertencias().stream().anyMatch(a -> PreflightEvaluador.VERIFICACION_SIMULADA.equals(a.codigo()));
        UUID decision = repo.insertarDecision(bufete, expedienteId, b.versionId(), TipoDecisionRevision.APROBAR_EXPEDIENTE,
                null, null, u.usuarioId(), null, b.contenidoHash());
        repo.marcarAprobada(bufete, b.versionId(), u.usuarioId(), demostracion);
        Fase fase = b.seguimiento() == Seguimiento.NO_PRESENTADO ? Fase.LISTO_PARA_PRESENTAR : b.fase();
        if (repo.fijarFase(bufete, expedienteId, fase, revision) == 0) {
            throw ApiException.conflictoRevision(repo.base(bufete, expedienteId, false).orElseThrow(ApiException::noEncontrado).revision());
        }
        repo.hito(bufete, expedienteId, b.versionId(), TipoHito.APROBACION);
        avisos.avisar(new Aviso(bufete, b.responsableId(), TipoNotificacion.DECISION_REVISION, "Expediente aprobado: " + b.codigo(),
                "El revisor aprobó el expediente " + b.codigo() + (demostracion ? " (con comprobaciones SIMULADAS de demostración)." : "."),
                OBJ_EXPEDIENTE, expedienteId, "APROBACION:" + b.versionId()));
        auditoria.registrarDe(u, Acciones.EXPEDIENTE_APROBADO, OBJ_EXPEDIENTE, expedienteId,
                Map.of("version", b.versionNumero(), "demostracion", demostracion,
                        "contenidoHash", ContenidoCongelado.hex(b.contenidoHash())));
        return resultado(bufete, expedienteId, decision, pf.advertencias());
    }

    // ===== REV-07 =====

    public Resultado<ResultadoExpediente> observarExpediente(UsuarioSesion u, UUID expedienteId, String motivo, int revision,
                                                             String clave) {
        String ruta = "POST /expedientes/" + expedienteId + "/observar";
        return idempotencia.ejecutar(u.usuarioId(), clave, ruta, Map.of("revision", revision, C_MOTIVO, motivo == null ? "" : motivo),
                ResultadoExpediente.class, () -> observarInterno(u, expedienteId, motivo, revision));
    }

    private ResultadoExpediente observarInterno(UsuarioSesion u, UUID expedienteId, String motivo, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelExpediente(expedienteId);
        autorizacion.exigir(Permiso.REVISAR_APROBAR);
        String razon = motivoObligatorio(motivo);
        BaseRevision b = repo.base(bufete, expedienteId, true).orElseThrow(ApiException::noEncontrado);
        exigirIndependiente(u, b, repo.preparadores(bufete, b.versionId()));
        exigirRemitida(b);
        if (b.revision() != revision) {
            throw ApiException.conflictoRevision(b.revision());
        }
        UUID decision = repo.insertarDecision(bufete, expedienteId, b.versionId(), TipoDecisionRevision.OBSERVAR_EXPEDIENTE,
                null, null, u.usuarioId(), razon, b.contenidoHash());
        repo.marcarObservada(bufete, b.versionId());
        Fase fase = b.seguimiento() == Seguimiento.NO_PRESENTADO ? Fase.REQUIERE_SUBSANACION : b.fase();
        if (repo.fijarFase(bufete, expedienteId, fase, revision) == 0) {
            throw ApiException.conflictoRevision(repo.base(bufete, expedienteId, false).orElseThrow(ApiException::noEncontrado).revision());
        }
        repo.hito(bufete, expedienteId, b.versionId(), TipoHito.OBSERVACION);
        avisos.avisar(new Aviso(bufete, b.responsableId(), TipoNotificacion.DECISION_REVISION, "Expediente observado: " + b.codigo(),
                "El revisor observó el expediente " + b.codigo() + ": " + razon, OBJ_EXPEDIENTE, expedienteId,
                "OBSERVACION:" + b.versionId()));
        auditoria.registrarDe(u, Acciones.EXPEDIENTE_OBSERVADO, OBJ_EXPEDIENTE, expedienteId,
                Map.of("version", b.versionNumero(), "contenidoHash", ContenidoCongelado.hex(b.contenidoHash())));
        return resultado(bufete, expedienteId, decision, List.of());
    }

    // ===== REV-09 =====

    @Transactional(readOnly = true)
    public List<DecisionVista> decisiones(UsuarioSesion u, UUID expedienteId) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelExpediente(expedienteId);
        return repo.decisiones(bufete, expedienteId);
    }

    // ===== internos =====

    private Preflight calcular(UsuarioSesion u, UUID bufete, UUID expedienteId, UUID versionId, int numero, EstadoVersion estado,
                               BaseRevision b, Set<UUID> preparadores) {
        PreflightEvaluador.Resultado r = PreflightEvaluador.evaluar(repo.filasDocumentos(bufete, versionId),
                verificaciones.filasComprobaciones(bufete, expedienteId), b.bufeteDemostracion(), LocalDate.now(PANAMA));
        Independencia ind = independencia(u, b, preparadores);
        boolean puede = estado == EstadoVersion.REMITIDA && r.bloqueos().isEmpty() && ind.cumple();
        return new Preflight(expedienteId, versionId, numero, estado, puede, b.bufeteDemostracion(), ind, r.bloqueos(),
                r.advertencias());
    }

    private static Independencia independencia(UsuarioSesion u, BaseRevision b, Set<UUID> preparadores) {
        boolean responsable = u.usuarioId().equals(b.responsableId());
        boolean preparador = preparadores.contains(u.usuarioId());
        boolean asignado = u.usuarioId().equals(b.revisorId());
        String motivo = responsable ? "Es el responsable del caso: no puede aprobarlo."
                : preparador ? "Preparó esta versión: no puede aprobarla."
                : !asignado ? "No es el revisor asignado a este caso." : null;
        return new Independencia(motivo == null, asignado, responsable, preparador, motivo);
    }

    /** D05 en el servidor: revisor asignado, distinto del responsable y de los preparadores de la version. */
    private static void exigirIndependiente(UsuarioSesion u, BaseRevision b, Set<UUID> preparadores) {
        Independencia ind = independencia(u, b, preparadores);
        if (ind.esResponsable() || ind.esPreparador()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "AUTOAPROBACION_PROHIBIDA",
                    "No puede decidir sobre un caso que usted responde o preparó; lo decide un revisor independiente.");
        }
        if (!ind.esRevisorAsignado()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "REVISOR_NO_ASIGNADO", "Solo decide el revisor asignado a este caso.");
        }
    }

    private static void exigirRemitida(BaseRevision b) {
        if (b.cerrado()) {
            throw ApiException.conflicto("EXPEDIENTE_CERRADO", "El expediente está cerrado.");
        }
        if (b.versionEstado() != EstadoVersion.REMITIDA) {
            throw ApiException.conflicto("VERSION_NO_REMITIDA", "Solo se decide sobre una versión remitida a revisión.");
        }
    }

    private AdjuntoCtx adjuntoVisible(UUID bufete, String adjuntoId) {
        UUID id;
        try {
            id = UUID.fromString(adjuntoId == null ? "" : adjuntoId.trim());
        } catch (IllegalArgumentException e) {
            throw ApiException.noEncontrado();
        }
        return adjuntos.visible(bufete, id).orElseThrow(ApiException::noEncontrado);
    }

    private BaseRevision baseParaDecidir(UsuarioSesion u, UUID bufete, AdjuntoCtx a) {
        autorizacion.exigir(Permiso.REVISAR_APROBAR);
        BaseRevision b = repo.base(bufete, a.adjunto().expedienteId(), true).orElseThrow(ApiException::noEncontrado);
        exigirIndependiente(u, b, repo.preparadores(bufete, b.versionId()));
        exigirRemitida(b);
        if (!b.versionId().equals(a.adjunto().versionId())) {
            throw ApiException.conflicto("VERSION_NO_REMITIDA", "El documento no pertenece a la versión en revisión.");
        }
        return b;
    }

    private DecisionDocumento decisionDocumento(UUID bufete, UUID decision, TipoDecisionRevision tipo, AdjuntoVista adj,
                                                EstadoAdjunto estado, String motivo) {
        return new DecisionDocumento(decision, tipo, adj.id(), adj.requisitoId(), adj.requisitoCodigo(), estado,
                repo.estadoRequisito(bufete, adj.requisitoId()).orElse(null), motivo, OffsetDateTime.now());
    }

    private ResultadoExpediente resultado(UUID bufete, UUID expedienteId, UUID decision, List<Bloqueo> advertencias) {
        BaseRevision d = repo.base(bufete, expedienteId, false).orElseThrow(ApiException::noEncontrado);
        boolean demo = d.versionEstado() == EstadoVersion.APROBADA && advertencias.stream()
                .anyMatch(a -> PreflightEvaluador.VERIFICACION_SIMULADA.equals(a.codigo())) && d.bufeteDemostracion();
        return new ResultadoExpediente(expedienteId, d.codigo(), d.versionId(), d.versionNumero(), d.versionEstado(), d.fase(),
                d.seguimiento(), d.revision(), demo, decision, ContenidoCongelado.hex(d.contenidoHash()), advertencias);
    }

    private Persona persona(UUID bufete, UUID id) {
        return miembros.buscar(bufete, id).map((Miembro m) -> new Persona(m.id(), m.nombre())).orElse(new Persona(id, null));
    }

    private static String motivoObligatorio(String motivo) {
        String t = motivo == null ? "" : motivo.trim();
        if (t.isEmpty()) {
            throw ApiException.invalido("MOTIVO_REQUERIDO", "Observar exige indicar el motivo.",
                    List.of(new ApiException.Campo(C_MOTIVO, "Obligatorio")));
        }
        if (t.length() > MAX_MOTIVO) {
            throw ApiException.invalido("VALIDACION", "Revise los campos indicados.",
                    List.of(new ApiException.Campo(C_MOTIVO, "Máximo " + MAX_MOTIVO + " caracteres")));
        }
        return t;
    }

    /** JSON con las claves ordenadas: la huella no depende del orden en que se guardaron los datos. */
    private String canonico(String json) {
        try {
            Object arbol = mapper.readValue(json == null || json.isBlank() ? "{}" : json, Object.class);
            return mapper.writeValueAsString(arbol);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Datos de formulario ilegibles", e);
        }
    }
}
