package pa.tramites.portal.poder.infra;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.poder.app.PoderRepositorio;
import pa.tramites.portal.poder.dominio.EstadoRepresentacion;
import pa.tramites.portal.poder.dominio.PoderVistas.Decision;
import pa.tramites.portal.poder.dominio.TipoDecision;

/** SQL parametrizado de poderes (representacion, decisiones). La visibilidad se decide en SQL con las funciones fn_*. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class PoderJdbcRepo implements PoderRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_ID = "id";
    private static final String P_REVISION = "revision";
    private static final String P_CLIENTE = "cliente";

    private static final String SELECT = """
            SELECT r.representacion_id, r.cliente_id, c.nombres || ' ' || c.apellidos AS cliente_nombre, r.abogado_id,
                   ab.nombre_completo AS abogado_nombre, r.alcance, r.facultades, r.desde, r.hasta, r.estado,
                   r.documento_id, r.referencia_documental, r.registrada_por, rg.nombre_completo AS registrada_nombre,
                   r.registrada_en, r.revocada_en, r.motivo_revocacion, r.revision
              FROM portal.representacion r
              JOIN portal.cliente c ON c.bufete_id = r.bufete_id AND c.cliente_id = r.cliente_id
              JOIN portal.miembro ab ON ab.bufete_id = r.bufete_id AND ab.usuario_id = r.abogado_id
              JOIN portal.miembro rg ON rg.bufete_id = r.bufete_id AND rg.usuario_id = r.registrada_por
            """;

    /** Relacion de acceso al poder: cliente, representado/registrador, o revisor independiente (pendiente o ya decidido). */
    private static final String VISIBLE = """
               AND (portal.fn_nivel_cliente(r.cliente_id) IS NOT NULL
                    OR portal.ctx_usuario() IN (r.abogado_id, r.registrada_por)
                    OR (EXISTS (SELECT 1 FROM portal.miembro_rol mr
                                 WHERE mr.usuario_id = portal.ctx_usuario() AND mr.rol = 'REVISOR')
                        AND (r.estado = 'EN_REVISION'
                             OR EXISTS (SELECT 1 FROM portal.decision_representacion d
                                         WHERE d.bufete_id = r.bufete_id AND d.representacion_id = r.representacion_id
                                           AND d.revisor_id = portal.ctx_usuario()))))
            """;

    private final JdbcClient jdbc;

    public PoderJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insertar(Nuevo n) {
        jdbc.sql("""
                INSERT INTO portal.representacion (representacion_id, bufete_id, cliente_id, abogado_id, alcance,
                       facultades, desde, hasta, referencia_documental, registrada_por)
                VALUES (:id, :bufete, :cliente, :abogado, :alcance, CAST(:facultades AS text[]), :desde,
                        CAST(:hasta AS date), CAST(:referencia AS text), :registradaPor)
            """)
                .param(P_ID, n.id())
                .param(P_BUFETE, n.bufeteId())
                .param(P_CLIENTE, n.clienteId())
                .param("abogado", n.abogadoId())
                .param("alcance", n.alcance())
                .param("facultades", n.facultades().toArray(String[]::new))
                .param("desde", n.desde())
                .param("hasta", n.hasta())
                .param("referencia", n.referenciaDocumental())
                .param("registradaPor", n.registradaPor())
                .update();
    }

    @Override
    public Optional<Fila> buscar(UUID bufeteId, UUID id) {
        return jdbc.sql(SELECT + " WHERE r.bufete_id = :bufete AND r.representacion_id = :id")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query(PoderJdbcRepo::fila)
                .optional();
    }

    @Override
    public Optional<Fila> visible(UUID bufeteId, UUID id) {
        return jdbc.sql(SELECT + " WHERE r.bufete_id = :bufete AND r.representacion_id = :id " + VISIBLE)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query(PoderJdbcRepo::fila)
                .optional();
    }

    @Override
    public List<Fila> deCliente(UUID bufeteId, UUID clienteId) {
        return jdbc.sql(SELECT + " WHERE r.bufete_id = :bufete AND r.cliente_id = :cliente "
                + " ORDER BY r.registrada_en DESC, r.representacion_id")
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .query(PoderJdbcRepo::fila)
                .list();
    }

    @Override
    public List<Fila> pendientes(UUID bufeteId) {
        return jdbc.sql(SELECT + """

                 WHERE r.bufete_id = :bufete AND r.estado = 'EN_REVISION'
                   AND portal.ctx_usuario() NOT IN (r.abogado_id, r.registrada_por)
                 ORDER BY r.registrada_en, r.representacion_id
            """)
                .param(P_BUFETE, bufeteId)
                .query(PoderJdbcRepo::fila)
                .list();
    }

    @Override
    public List<Fila> deAbogadoYCliente(UUID bufeteId, UUID clienteId, UUID abogadoId) {
        return jdbc.sql(SELECT + """

                 WHERE r.bufete_id = :bufete AND r.cliente_id = :cliente AND r.abogado_id = :abogado
                 ORDER BY r.registrada_en DESC, r.representacion_id
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .param("abogado", abogadoId)
                .query(PoderJdbcRepo::fila)
                .list();
    }

    @Override
    public List<Decision> decisiones(UUID bufeteId, UUID id) {
        return jdbc.sql("""
                SELECT d.decision_id, d.decision, d.revisor_id, m.nombre_completo, d.motivo, d.creado_en
                  FROM portal.decision_representacion d
                  JOIN portal.miembro m ON m.bufete_id = d.bufete_id AND m.usuario_id = d.revisor_id
                 WHERE d.bufete_id = :bufete AND d.representacion_id = :id
                 ORDER BY d.creado_en, d.decision_id
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query((rs, n) -> new Decision(rs.getObject("decision_id", UUID.class),
                        TipoDecision.valueOf(rs.getString("decision")), rs.getObject("revisor_id", UUID.class),
                        rs.getString("nombre_completo"), rs.getString("motivo"),
                        rs.getObject("creado_en", OffsetDateTime.class)))
                .list();
    }

    @Override
    public void insertarDecision(UUID bufeteId, UUID id, UUID revisorId, String decision, String motivo,
                                 String evidenciaJson) {
        jdbc.sql("""
                INSERT INTO portal.decision_representacion (bufete_id, representacion_id, revisor_id, decision, motivo,
                       evidencia)
                VALUES (:bufete, :id, :revisor, :decision, CAST(:motivo AS text), CAST(:evidencia AS jsonb))
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .param("revisor", revisorId)
                .param("decision", decision)
                .param("motivo", motivo)
                .param("evidencia", evidenciaJson)
                .update();
    }

    @Override
    public int cambiarEstado(UUID bufeteId, UUID id, EstadoRepresentacion nuevo, int revision) {
        return jdbc.sql("""
                UPDATE portal.representacion SET estado = :estado, revision = revision + 1
                 WHERE bufete_id = :bufete AND representacion_id = :id AND revision = :revision AND estado = 'EN_REVISION'
            """)
                .param("estado", nuevo.name())
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public int revocar(UUID bufeteId, UUID id, UUID por, String motivo, int revision) {
        return jdbc.sql("""
                UPDATE portal.representacion
                   SET estado = 'REVOCADA', revocada_en = now(), revocada_por = :por, motivo_revocacion = :motivo,
                       revision = revision + 1
                 WHERE bufete_id = :bufete AND representacion_id = :id AND revision = :revision AND estado = 'APROBADA'
            """)
                .param("por", por)
                .param("motivo", motivo)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public int fijarDocumento(UUID bufeteId, UUID id, UUID documentoId, int revision) {
        return jdbc.sql("""
                UPDATE portal.representacion SET documento_id = :documento, revision = revision + 1
                 WHERE bufete_id = :bufete AND representacion_id = :id AND revision = :revision AND estado = 'EN_REVISION'
            """)
                .param("documento", documentoId)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public Optional<Soporte> soporte(UUID bufeteId, UUID documentoId) {
        return jdbc.sql("""
                SELECT estado_seguridad, encode(sha256, 'hex') AS huella FROM portal.documento
                 WHERE bufete_id = :bufete AND documento_id = :id
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, documentoId)
                .query((rs, n) -> new Soporte(rs.getString("estado_seguridad"), rs.getString("huella")))
                .optional();
    }

    @Override
    public Optional<BaseActuar> baseActuar(UUID bufeteId, UUID expedienteId) {
        return jdbc.sql("""
                SELECT e.cliente_id, e.responsable_id, m.activo, m.idoneidad_vigente_hasta,
                       EXISTS (SELECT 1 FROM portal.miembro_rol r WHERE r.usuario_id = m.usuario_id AND r.rol = 'ABOGADO')
                           AS es_abogado
                  FROM portal.expediente e
                  JOIN portal.miembro m ON m.bufete_id = e.bufete_id AND m.usuario_id = e.responsable_id
                 WHERE e.bufete_id = :bufete AND e.expediente_id = :id
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, expedienteId)
                .query((rs, n) -> new BaseActuar(rs.getObject("cliente_id", UUID.class),
                        rs.getObject("responsable_id", UUID.class), rs.getBoolean("activo"), rs.getBoolean("es_abogado"),
                        rs.getObject("idoneidad_vigente_hasta", LocalDate.class)))
                .optional();
    }

    @Override
    public boolean puedeActuarSql(UUID expedienteId, LocalDate fecha, String facultad) {
        return Boolean.TRUE.equals(jdbc.sql("SELECT portal.fn_puede_actuar(:expediente, :fecha, CAST(:facultad AS text))")
                .param("expediente", expedienteId)
                .param("fecha", fecha)
                .param("facultad", facultad)
                .query(Boolean.class)
                .single());
    }

    private static Fila fila(ResultSet rs, int n) throws SQLException {
        return new Fila(rs.getObject("representacion_id", UUID.class), rs.getObject("cliente_id", UUID.class),
                rs.getString("cliente_nombre"), rs.getObject("abogado_id", UUID.class), rs.getString("abogado_nombre"),
                rs.getString("alcance"), textoArray(rs.getArray("facultades")), rs.getObject("desde", LocalDate.class),
                rs.getObject("hasta", LocalDate.class), EstadoRepresentacion.valueOf(rs.getString("estado")),
                rs.getObject("documento_id", UUID.class), rs.getString("referencia_documental"),
                rs.getObject("registrada_por", UUID.class), rs.getString("registrada_nombre"),
                rs.getObject("registrada_en", OffsetDateTime.class), rs.getObject("revocada_en", OffsetDateTime.class),
                rs.getString("motivo_revocacion"), rs.getInt(P_REVISION));
    }

    static List<String> textoArray(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        Object[] valores = (Object[]) array.getArray();
        return Arrays.stream(valores).map(String::valueOf).toList();
    }
}
