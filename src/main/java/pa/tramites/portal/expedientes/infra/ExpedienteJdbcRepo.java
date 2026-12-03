package pa.tramites.portal.expedientes.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.clientes.dominio.AsignacionVista;
import pa.tramites.portal.clientes.dominio.TipoAsignacion;
import pa.tramites.portal.expedientes.app.ExpedienteRepositorio;
import pa.tramites.portal.expedientes.dominio.EstadoRequisito;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.AgendaItem;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Admin;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Base;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Detalle;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.FormularioFijado;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Persona;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Requisito;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Resumen;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.VersionActual;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.seguridad.NivelAcceso;

/**
 * SQL parametrizado de expedientes. La relacion de acceso se evalua en SQL ({@code fn_nivel_expediente}) y las
 * listas son ordenables solo por una lista blanca (sin concatenar texto del cliente).
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class ExpedienteJdbcRepo implements ExpedienteRepositorio {

    private static final String P_VERSION = "version";
    private static final String COL_EXPEDIENTE_ID = "expediente_id";
    private static final String COL_CLIENTE_ID = "cliente_id";
    private static final String P_SEGUIMIENTO = "seguimiento";
    private static final String P_LIMITE = "limite";
    private static final String P_DESPLAZAMIENTO = "desplazamiento";
    private static final String P_MOTIVO = "motivo";

    private static final String P_BUFETE = "bufete";
    private static final String P_ID = "id";
    private static final String P_REVISION = "revision";
    private static final String P_CLIENTE = "cliente";
    private static final String P_RESPONSABLE = "responsable";
    private static final String P_DESDE = "desde";
    private static final String P_HASTA = "hasta";
    private static final String COL_REVISION = "revision";
    private static final String COL_VENCIDO = "vencido";
    private static final String COL_NIVEL = "nivel";
    private static final String COL_CLIENTE_NOMBRE = "cliente_nombre";
    private static final String COL_RESPONSABLE_ID = "responsable_id";
    private static final String COL_RESPONSABLE_NOMBRE = "responsable_nombre";
    private static final String COL_VENCE_EN = "vence_en";
    private static final String COL_CODIGO = "codigo";

    private static final String COLUMNAS_RESUMEN = """
            e.expediente_id, e.codigo, e.cliente_id, c.nombres || ' ' || c.apellidos AS cliente_nombre, e.modalidad_id,
            m.codigo AS modalidad_codigo, m.nombre AS modalidad_nombre, m.es_residencia, e.fase, e.seguimiento,
            e.responsable_id, r.nombre_completo AS responsable_nombre, e.revisor_id, rv.nombre_completo AS revisor_nombre,
            e.vence_en, e.vence_motivo,
            (e.cerrado_en IS NULL AND e.vence_en IS NOT NULL AND e.vence_en < portal.fn_hoy()) AS vencido,
            e.creado_en, e.revision, nv.nivel,
            (SELECT max(vr.remitida_en) FROM portal.expediente_version vr
              WHERE vr.bufete_id = e.bufete_id AND vr.expediente_id = e.expediente_id) AS remitida_en
            """;

    private static final String JOINS = """
              FROM portal.expediente e
              JOIN portal.cliente c ON c.bufete_id = e.bufete_id AND c.cliente_id = e.cliente_id
              JOIN catalogo.modalidad m ON m.modalidad_id = e.modalidad_id
              JOIN portal.miembro r ON r.bufete_id = e.bufete_id AND r.usuario_id = e.responsable_id
              LEFT JOIN portal.miembro rv ON rv.bufete_id = e.bufete_id AND rv.usuario_id = e.revisor_id
             CROSS JOIN LATERAL (SELECT portal.fn_nivel_expediente(e.expediente_id) AS nivel) nv
            """;

    private static final String FILTROS = """
             WHERE e.bufete_id = :bufete AND nv.nivel IS NOT NULL
               AND (CAST(:fase AS text) IS NULL OR e.fase = CAST(:fase AS text))
               AND (CAST(:seguimiento AS text) IS NULL OR e.seguimiento = CAST(:seguimiento AS text))
               AND (CAST(:cliente AS uuid) IS NULL OR e.cliente_id = CAST(:cliente AS uuid))
               AND (CAST(:venceHasta AS date) IS NULL
                    OR (e.cerrado_en IS NULL AND e.vence_en IS NOT NULL AND e.vence_en <= CAST(:venceHasta AS date)))
               AND (NOT :soloMios OR e.responsable_id = portal.ctx_usuario())
               AND (NOT :soloRemitidos OR EXISTS (SELECT 1 FROM portal.expediente_version vx
                                                   WHERE vx.bufete_id = e.bufete_id AND vx.expediente_id = e.expediente_id
                                                     AND vx.remitida_en IS NOT NULL))
               AND (NOT :soloVencidos
                    OR (e.cerrado_en IS NULL AND e.vence_en IS NOT NULL AND e.vence_en < portal.fn_hoy()))
               AND NOT EXISTS (SELECT 1 FROM unnest(CAST(:tokens AS text[])) tk
                                WHERE (e.codigo || ' ' || c.nombres || ' ' || c.apellidos) NOT ILIKE '%' || tk || '%')
            """;

    private static final String SELECT_ADMIN = """
            SELECT e.expediente_id, e.codigo, e.cliente_id, c.nombres || ' ' || c.apellidos AS cliente_nombre,
                   m.codigo AS modalidad_codigo, e.fase, e.seguimiento, e.responsable_id,
                   r.nombre_completo AS responsable_nombre, e.vence_en,
                   (e.cerrado_en IS NULL AND e.vence_en IS NOT NULL AND e.vence_en < portal.fn_hoy()) AS vencido,
                   e.revision
              FROM portal.expediente e
              JOIN portal.cliente c ON c.bufete_id = e.bufete_id AND c.cliente_id = e.cliente_id
              JOIN catalogo.modalidad m ON m.modalidad_id = e.modalidad_id
              JOIN portal.miembro r ON r.bufete_id = e.bufete_id AND r.usuario_id = e.responsable_id
             WHERE e.bufete_id = :bufete
            """;

    private static final String FILTROS_ADMIN = """
               AND (CAST(:responsable AS uuid) IS NULL OR e.responsable_id = CAST(:responsable AS uuid))
               AND (CAST(:cliente AS uuid) IS NULL OR e.cliente_id = CAST(:cliente AS uuid))
            """;

    /** Vencimientos y citas de los casos autorizados: una fila por hecho (VENCIMIENTO o CITA). */
    private static final String ITEMS_AGENDA = """
            WITH items AS (
                SELECT 'VENCIMIENTO' AS tipo, e.vence_en AS fecha, CAST(NULL AS timestamptz) AS hora, e.expediente_id,
                       e.codigo, c.nombres || ' ' || c.apellidos AS cliente_nombre, e.responsable_id,
                       r.nombre_completo AS responsable_nombre, e.vence_motivo AS detalle,
                       (e.vence_en < portal.fn_hoy()) AS vencido
                  FROM portal.expediente e
                  JOIN portal.cliente c ON c.bufete_id = e.bufete_id AND c.cliente_id = e.cliente_id
                  JOIN portal.miembro r ON r.bufete_id = e.bufete_id AND r.usuario_id = e.responsable_id
                 CROSS JOIN LATERAL (SELECT portal.fn_nivel_expediente(e.expediente_id) AS nivel) nv
                 WHERE e.bufete_id = :bufete AND nv.nivel IS NOT NULL AND e.cerrado_en IS NULL AND e.vence_en IS NOT NULL
                   AND (CAST(:desde AS date) IS NULL OR e.vence_en >= CAST(:desde AS date))
                   AND (CAST(:hasta AS date) IS NULL OR e.vence_en <= CAST(:hasta AS date))
                UNION ALL
                SELECT 'CITA', (a.fecha_cita AT TIME ZONE 'America/Panama')::date, a.fecha_cita, e.expediente_id, e.codigo,
                       c.nombres || ' ' || c.apellidos, e.responsable_id, r.nombre_completo,
                       COALESCE(a.detalle, a.referencia), false
                  FROM portal.actuacion_snm a
                  JOIN portal.expediente e ON e.bufete_id = a.bufete_id AND e.expediente_id = a.expediente_id
                  JOIN portal.cliente c ON c.bufete_id = e.bufete_id AND c.cliente_id = e.cliente_id
                  JOIN portal.miembro r ON r.bufete_id = e.bufete_id AND r.usuario_id = e.responsable_id
                 CROSS JOIN LATERAL (SELECT portal.fn_nivel_expediente(e.expediente_id) AS nivel) nv
                 WHERE a.bufete_id = :bufete AND a.tipo = 'CITA' AND nv.nivel IS NOT NULL AND e.cerrado_en IS NULL
                   AND (a.fecha_cita AT TIME ZONE 'America/Panama')::date >= COALESCE(CAST(:desde AS date), portal.fn_hoy())
                   AND (CAST(:hasta AS date) IS NULL OR (a.fecha_cita AT TIME ZONE 'America/Panama')::date <= CAST(:hasta AS date))
            )
            """;

    /** Citas futuras (la cita aun no ocurrio) de los casos autorizados. */
    private static final String FROM_CITAS = """
              FROM portal.actuacion_snm a
              JOIN portal.expediente e ON e.bufete_id = a.bufete_id AND e.expediente_id = a.expediente_id
              JOIN portal.cliente c ON c.bufete_id = e.bufete_id AND c.cliente_id = e.cliente_id
              JOIN portal.miembro r ON r.bufete_id = e.bufete_id AND r.usuario_id = e.responsable_id
             CROSS JOIN LATERAL (SELECT portal.fn_nivel_expediente(e.expediente_id) AS nivel) nv
             WHERE a.bufete_id = :bufete AND a.tipo = 'CITA' AND nv.nivel IS NOT NULL AND e.cerrado_en IS NULL
               AND a.fecha_cita >= now()
            """;

    private final JdbcClient jdbc;

    public ExpedienteJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String siguienteCodigo() {
        return jdbc.sql("select portal.fn_siguiente_codigo_expediente()").query(String.class).single();
    }

    @Override
    public void insertar(Nuevo n) {
        // version_actual_id es una FK DIFERIDA: la version se inserta a continuacion, en la misma transaccion.
        jdbc.sql("""
                INSERT INTO portal.expediente (expediente_id, bufete_id, cliente_id, codigo, modalidad_id,
                       formulario_version_id, responsable_id, version_actual_id, es_demostracion, creado_por)
                VALUES (:id, :bufete, :cliente, :codigo, :modalidad, :formulario, :responsable, :version,
                        (SELECT b.modo = 'DEMOSTRACION' FROM portal.bufete b WHERE b.bufete_id = :bufete), :creadoPor)
            """)
                .param(P_ID, n.id())
                .param(P_BUFETE, n.bufeteId())
                .param(P_CLIENTE, n.clienteId())
                .param(COL_CODIGO, n.codigo())
                .param("modalidad", n.modalidadId())
                .param("formulario", n.formularioVersionId())
                .param(P_RESPONSABLE, n.responsableId())
                .param(P_VERSION, n.versionId())
                .param("creadoPor", n.creadoPor())
                .update();
        jdbc.sql("""
                INSERT INTO portal.expediente_version (version_id, bufete_id, expediente_id, numero, estado)
                VALUES (:version, :bufete, :id, 1, 'BORRADOR')
            """)
                .param(P_VERSION, n.versionId())
                .param(P_BUFETE, n.bufeteId())
                .param(P_ID, n.id())
                .update();
        jdbc.sql("""
                INSERT INTO portal.expediente_hito (bufete_id, expediente_id, version_id, tipo)
                VALUES (:bufete, :id, :version, 'APERTURA')
            """)
                .param(P_BUFETE, n.bufeteId())
                .param(P_ID, n.id())
                .param(P_VERSION, n.versionId())
                .update();
    }

    @Override
    public int crearRequisitos(UUID bufeteId, UUID versionId, UUID formularioVersionId) {
        return jdbc.sql("""
                INSERT INTO portal.requisito_expediente (bufete_id, version_id, requisito_def_id, aplica, estado)
                SELECT :bufete, :version, r.requisito_def_id, (r.aplica_si IS NULL),
                       CASE WHEN r.aplica_si IS NULL THEN 'SIN_EVIDENCIA' ELSE 'NO_APLICA' END
                  FROM catalogo.requisito_def r WHERE r.formulario_version_id = :formulario
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .param("formulario", formularioVersionId)
                .update();
    }

    @Override
    public Optional<Detalle> detalle(UUID bufeteId, UUID id) {
        Optional<Detalle> cabecera = jdbc.sql("SELECT " + COLUMNAS_RESUMEN + """
                , e.es_demostracion, e.cerrado_en,
                       fv.formulario_version_id, fv.numero AS fv_numero, fv.estado AS fv_estado, fv.fuente AS fv_fuente,
                       fv.fecha_revision AS fv_fecha, fv.a_validar AS fv_a_validar,
                       va.version_id, va.numero AS va_numero, va.estado AS va_estado, va.datos_revision
                """ + JOINS + """

                  JOIN catalogo.formulario_version fv ON fv.formulario_version_id = e.formulario_version_id
                  JOIN portal.expediente_version va ON va.bufete_id = e.bufete_id AND va.version_id = e.version_actual_id
                 WHERE e.bufete_id = :bufete AND e.expediente_id = :id
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query(ExpedienteJdbcRepo::mapearDetalle)
                .optional();
        return cabecera.map(d -> conRequisitos(bufeteId, d));
    }

    private Detalle conRequisitos(UUID bufeteId, Detalle d) {
        List<Requisito> requisitos = jdbc.sql("""
                SELECT re.requisito_id, rd.codigo, rd.nombre, rd.tipo, rd.obligatorio, re.aplica, re.estado, re.observacion
                  FROM portal.requisito_expediente re
                  JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
                 WHERE re.bufete_id = :bufete AND re.version_id = :version
                 ORDER BY rd.orden, rd.codigo
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, d.versionActual().id())
                .query((rs, n) -> new Requisito(rs.getObject("requisito_id", UUID.class), rs.getString(COL_CODIGO),
                        rs.getString("nombre"), rs.getString("tipo"), rs.getBoolean("obligatorio"),
                        rs.getBoolean("aplica"), EstadoRequisito.valueOf(rs.getString("estado")),
                        rs.getString("observacion")))
                .list();
        return new Detalle(d.id(), d.codigo(), d.clienteId(), d.clienteNombre(), d.modalidadId(), d.modalidadCodigo(),
                d.modalidadNombre(), d.esResidencia(), d.fase(), d.seguimiento(), d.responsable(), d.revisor(),
                d.venceEn(), d.venceMotivo(), d.vencido(), d.esDemostracion(), d.cerradoEn(), d.creadoEn(),
                d.revision(), d.nivel(), d.formulario(), d.versionActual(), requisitos, d.acciones());
    }

    @Override
    public Optional<Base> base(UUID bufeteId, UUID id) {
        return jdbc.sql("""
                SELECT e.expediente_id, e.codigo, e.cliente_id, c.abogado_titular_id, e.responsable_id, e.revisor_id,
                       e.fase, e.seguimiento, (e.cerrado_en IS NOT NULL) AS cerrado, e.vence_en, e.revision
                  FROM portal.expediente e
                  JOIN portal.cliente c ON c.bufete_id = e.bufete_id AND c.cliente_id = e.cliente_id
                 WHERE e.bufete_id = :bufete AND e.expediente_id = :id
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query((rs, n) -> new Base(rs.getObject(COL_EXPEDIENTE_ID, UUID.class), rs.getString(COL_CODIGO),
                        rs.getObject(COL_CLIENTE_ID, UUID.class), rs.getObject("abogado_titular_id", UUID.class),
                        rs.getObject(COL_RESPONSABLE_ID, UUID.class), rs.getObject("revisor_id", UUID.class),
                        Fase.valueOf(rs.getString("fase")), Seguimiento.valueOf(rs.getString(P_SEGUIMIENTO)),
                        rs.getBoolean("cerrado"), rs.getObject(COL_VENCE_EN, LocalDate.class), rs.getInt(COL_REVISION)))
                .optional();
    }

    @Override
    public List<Resumen> listar(UUID bufeteId, Filtro f, Orden orden, int pagina, int tamano) {
        String ordenSql = switch (orden) {
            case VENCE -> " ORDER BY e.vence_en ASC NULLS LAST, e.creado_en DESC, e.expediente_id";
            case CODIGO -> " ORDER BY e.codigo, e.expediente_id";
            case REMISION -> " ORDER BY remitida_en DESC NULLS LAST, e.expediente_id";
            default -> " ORDER BY e.creado_en DESC, e.expediente_id";
        };
        return enlazar(jdbc.sql("SELECT " + COLUMNAS_RESUMEN + JOINS + FILTROS + ordenSql
                + " LIMIT :limite OFFSET :desplazamiento"), bufeteId, f)
                .param(P_LIMITE, tamano)
                .param(P_DESPLAZAMIENTO, (long) pagina * tamano)
                .query(ExpedienteJdbcRepo::mapearResumen)
                .list();
    }

    @Override
    public long contar(UUID bufeteId, Filtro f) {
        return enlazar(jdbc.sql("SELECT count(*) " + JOINS + FILTROS), bufeteId, f).query(Long.class).single();
    }

    private static JdbcClient.StatementSpec enlazar(JdbcClient.StatementSpec spec, UUID bufeteId, Filtro f) {
        return spec.param(P_BUFETE, bufeteId)
                .param("fase", f.fase() == null ? null : f.fase().name())
                .param(P_SEGUIMIENTO, f.seguimiento() == null ? null : f.seguimiento().name())
                .param(P_CLIENTE, f.clienteId())
                .param("venceHasta", f.venceHasta())
                .param("soloMios", f.soloMios())
                .param("soloVencidos", f.soloVencidos())
                .param("soloRemitidos", f.soloRemitidos())
                .param("tokens", f.tokens().toArray(String[]::new));
    }

    @Override
    public List<AgendaItem> agenda(UUID bufeteId, LocalDate desde, LocalDate hasta, int pagina, int tamano) {
        return jdbc.sql(ITEMS_AGENDA + """
                SELECT * FROM items
                 ORDER BY fecha, hora NULLS FIRST, codigo, expediente_id
                 LIMIT :limite OFFSET :desplazamiento
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_DESDE, desde)
                .param(P_HASTA, hasta)
                .param(P_LIMITE, tamano)
                .param(P_DESPLAZAMIENTO, (long) pagina * tamano)
                .query(ExpedienteJdbcRepo::mapearAgenda)
                .list();
    }

    @Override
    public long contarAgenda(UUID bufeteId, LocalDate desde, LocalDate hasta) {
        return jdbc.sql(ITEMS_AGENDA + " SELECT count(*) FROM items")
                .param(P_BUFETE, bufeteId)
                .param(P_DESDE, desde)
                .param(P_HASTA, hasta)
                .query(Long.class)
                .single();
    }

    @Override
    public List<AgendaItem> citas(UUID bufeteId, int pagina, int tamano) {
        return jdbc.sql("""
                SELECT 'CITA' AS tipo, (a.fecha_cita AT TIME ZONE 'America/Panama')::date AS fecha, a.fecha_cita AS hora,
                       e.expediente_id, e.codigo, c.nombres || ' ' || c.apellidos AS cliente_nombre, e.responsable_id,
                       r.nombre_completo AS responsable_nombre, COALESCE(a.detalle, a.referencia) AS detalle,
                       false AS vencido
                """ + FROM_CITAS + """

                 ORDER BY a.fecha_cita, e.codigo, a.actuacion_id
                 LIMIT :limite OFFSET :desplazamiento
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_LIMITE, tamano)
                .param(P_DESPLAZAMIENTO, (long) pagina * tamano)
                .query(ExpedienteJdbcRepo::mapearAgenda)
                .list();
    }

    @Override
    public long contarCitas(UUID bufeteId) {
        return jdbc.sql("SELECT count(*) " + FROM_CITAS).param(P_BUFETE, bufeteId).query(Long.class).single();
    }

    private static AgendaItem mapearAgenda(ResultSet rs, int fila) throws SQLException {
        return new AgendaItem(rs.getString("tipo"), rs.getObject("fecha", LocalDate.class),
                rs.getObject(COL_EXPEDIENTE_ID, UUID.class), rs.getString(COL_CODIGO), rs.getString(COL_CLIENTE_NOMBRE),
                new Persona(rs.getObject(COL_RESPONSABLE_ID, UUID.class), rs.getString(COL_RESPONSABLE_NOMBRE)),
                rs.getString("detalle"), rs.getBoolean(COL_VENCIDO), rs.getObject("hora", OffsetDateTime.class));
    }

    @Override
    public List<AsignacionVista> historialAsignaciones(UUID bufeteId, UUID expedienteId) {
        return jdbc.sql("""
                SELECT a.asignacion_id, a.tipo, a.creado_en, a.actor_id, ac.nombre_completo AS actor_nombre,
                       a.anterior_id, an.nombre_completo AS anterior_nombre, a.nuevo_id,
                       nu.nombre_completo AS nuevo_nombre, a.motivo
                  FROM portal.asignacion_historial a
                  JOIN portal.miembro ac ON ac.bufete_id = a.bufete_id AND ac.usuario_id = a.actor_id
                  LEFT JOIN portal.miembro an ON an.bufete_id = a.bufete_id AND an.usuario_id = a.anterior_id
                  JOIN portal.miembro nu ON nu.bufete_id = a.bufete_id AND nu.usuario_id = a.nuevo_id
                 WHERE a.bufete_id = :bufete AND a.expediente_id = :expediente
                 ORDER BY a.creado_en DESC, a.asignacion_id
            """)
                .param(P_BUFETE, bufeteId)
                .param("expediente", expedienteId)
                .query((rs, n) -> new AsignacionVista(rs.getObject("asignacion_id", UUID.class),
                        TipoAsignacion.valueOf(rs.getString("tipo")), rs.getObject("creado_en", OffsetDateTime.class),
                        rs.getObject("actor_id", UUID.class), rs.getString("actor_nombre"),
                        rs.getObject("anterior_id", UUID.class), rs.getString("anterior_nombre"),
                        rs.getObject("nuevo_id", UUID.class), rs.getString("nuevo_nombre"), rs.getString(P_MOTIVO)))
                .list();
    }

    @Override
    public void fijarMotivo(String motivo) {
        jdbc.sql("select set_config('app.motivo', :motivo, true)")
                .param(P_MOTIVO, motivo == null ? "" : motivo)
                .query((rs, n) -> 1)
                .list();
    }

    @Override
    public int cambiarResponsable(UUID bufeteId, UUID id, UUID responsableId, int revision) {
        return jdbc.sql("""
                UPDATE portal.expediente SET responsable_id = :responsable, revision = revision + 1
                 WHERE bufete_id = :bufete AND expediente_id = :id AND revision = :revision
            """)
                .param(P_RESPONSABLE, responsableId)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public int asignarRevisor(UUID bufeteId, UUID id, UUID revisorId, int revision) {
        return jdbc.sql("""
                UPDATE portal.expediente SET revisor_id = :revisor, revision = revision + 1
                 WHERE bufete_id = :bufete AND expediente_id = :id AND revision = :revision
            """)
                .param("revisor", revisorId)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public int fijarVencimiento(UUID bufeteId, UUID id, LocalDate venceEn, String motivo, int revision) {
        return jdbc.sql("""
                UPDATE portal.expediente
                   SET vence_en = CAST(:vence AS date), vence_motivo = CAST(:motivo AS text), revision = revision + 1
                 WHERE bufete_id = :bufete AND expediente_id = :id AND revision = :revision
            """)
                .param("vence", venceEn)
                .param(P_MOTIVO, motivo)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public boolean esPreparador(UUID bufeteId, UUID expedienteId, UUID usuarioId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM portal.expediente_version_preparador p
                                 JOIN portal.expediente_version ev ON ev.bufete_id = p.bufete_id AND ev.version_id = p.version_id
                                WHERE p.bufete_id = :bufete AND ev.expediente_id = :expediente AND p.usuario_id = :usuario)
            """)
                .param(P_BUFETE, bufeteId)
                .param("expediente", expedienteId)
                .param("usuario", usuarioId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean bufeteEsDemostracion(UUID bufeteId) {
        return jdbc.sql("SELECT modo = 'DEMOSTRACION' FROM portal.bufete WHERE bufete_id = :bufete")
                .param(P_BUFETE, bufeteId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    @Override
    public List<Admin> listarAdmin(UUID bufeteId, UUID responsableId, UUID clienteId, int pagina, int tamano) {
        return jdbc.sql(SELECT_ADMIN + FILTROS_ADMIN + """

                 ORDER BY e.vence_en ASC NULLS LAST, e.codigo, e.expediente_id
                 LIMIT :limite OFFSET :desplazamiento
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_RESPONSABLE, responsableId)
                .param(P_CLIENTE, clienteId)
                .param(P_LIMITE, tamano)
                .param(P_DESPLAZAMIENTO, (long) pagina * tamano)
                .query(ExpedienteJdbcRepo::mapearAdmin)
                .list();
    }

    @Override
    public long contarAdmin(UUID bufeteId, UUID responsableId, UUID clienteId) {
        return jdbc.sql("SELECT count(*) FROM portal.expediente e WHERE e.bufete_id = :bufete" + FILTROS_ADMIN)
                .param(P_BUFETE, bufeteId)
                .param(P_RESPONSABLE, responsableId)
                .param(P_CLIENTE, clienteId)
                .query(Long.class)
                .single();
    }

    @Override
    public Optional<Admin> buscarAdmin(UUID bufeteId, UUID id) {
        return jdbc.sql(SELECT_ADMIN + " AND e.expediente_id = :id")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query(ExpedienteJdbcRepo::mapearAdmin)
                .optional();
    }

    @Override
    public List<Admin> expedientesDeResponsable(UUID bufeteId, UUID miembroId) {
        return listarAdmin(bufeteId, miembroId, null, 0, 500);
    }

    // ===== mapeo =====

    private static Persona persona(ResultSet rs, String idCol, String nombreCol) throws SQLException {
        UUID id = rs.getObject(idCol, UUID.class);
        return id == null ? null : new Persona(id, rs.getString(nombreCol));
    }

    private static Resumen mapearResumen(ResultSet rs, int fila) throws SQLException {
        return new Resumen(rs.getObject(COL_EXPEDIENTE_ID, UUID.class), rs.getString(COL_CODIGO),
                rs.getObject(COL_CLIENTE_ID, UUID.class), rs.getString(COL_CLIENTE_NOMBRE), rs.getShort("modalidad_id"),
                rs.getString("modalidad_codigo"), rs.getString("modalidad_nombre"), rs.getBoolean("es_residencia"),
                Fase.valueOf(rs.getString("fase")), Seguimiento.valueOf(rs.getString(P_SEGUIMIENTO)),
                persona(rs, COL_RESPONSABLE_ID, COL_RESPONSABLE_NOMBRE), persona(rs, "revisor_id", "revisor_nombre"),
                rs.getObject(COL_VENCE_EN, LocalDate.class), rs.getString("vence_motivo"), rs.getBoolean(COL_VENCIDO),
                rs.getObject("creado_en", OffsetDateTime.class), rs.getInt(COL_REVISION),
                NivelAcceso.valueOf(rs.getString(COL_NIVEL)), rs.getObject("remitida_en", OffsetDateTime.class));
    }

    private static Detalle mapearDetalle(ResultSet rs, int fila) throws SQLException {
        Resumen r = mapearResumen(rs, fila);
        FormularioFijado formulario = new FormularioFijado(rs.getObject("formulario_version_id", UUID.class),
                rs.getInt("fv_numero"), rs.getString("fv_estado"), rs.getString("fv_fuente"),
                rs.getObject("fv_fecha", LocalDate.class), rs.getBoolean("fv_a_validar"));
        VersionActual version = new VersionActual(rs.getObject("version_id", UUID.class), rs.getInt("va_numero"),
                EstadoVersion.valueOf(rs.getString("va_estado")), rs.getInt("datos_revision"));
        return new Detalle(r.id(), r.codigo(), r.clienteId(), r.clienteNombre(), r.modalidadId(), r.modalidadCodigo(),
                r.modalidadNombre(), r.esResidencia(), r.fase(), r.seguimiento(), r.responsable(), r.revisor(),
                r.venceEn(), r.venceMotivo(), r.vencido(), rs.getBoolean("es_demostracion"),
                rs.getObject("cerrado_en", OffsetDateTime.class), r.creadoEn(), r.revision(), r.nivel(), formulario,
                version, List.of(), null);
    }

    private static Admin mapearAdmin(ResultSet rs, int fila) throws SQLException {
        return new Admin(rs.getObject(COL_EXPEDIENTE_ID, UUID.class), rs.getString(COL_CODIGO),
                rs.getObject(COL_CLIENTE_ID, UUID.class), rs.getString(COL_CLIENTE_NOMBRE),
                rs.getString("modalidad_codigo"), Fase.valueOf(rs.getString("fase")),
                Seguimiento.valueOf(rs.getString(P_SEGUIMIENTO)),
                new Persona(rs.getObject(COL_RESPONSABLE_ID, UUID.class), rs.getString(COL_RESPONSABLE_NOMBRE)),
                rs.getObject(COL_VENCE_EN, LocalDate.class), rs.getBoolean(COL_VENCIDO), rs.getInt(COL_REVISION));
    }
}
