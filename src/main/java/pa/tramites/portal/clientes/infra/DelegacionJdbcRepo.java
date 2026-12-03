package pa.tramites.portal.clientes.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.clientes.app.DelegacionRepositorio;
import pa.tramites.portal.clientes.dominio.DelegacionVista;

/** SQL parametrizado de delegaciones (RLS por bufete + filtro explicito). */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class DelegacionJdbcRepo implements DelegacionRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_CLIENTE = "cliente";
    private static final String P_EXPEDIENTE = "expediente";
    private static final String P_ASISTENTE = "asistente";

    private static final String SELECT_VISTA = """
            SELECT d.delegacion_id, d.asistente_id, a.nombre_completo AS asistente_nombre, d.cliente_id,
                   c.nombres || ' ' || c.apellidos AS cliente_nombre, d.expediente_id, e.codigo AS expediente_codigo,
                   d.permite_edicion, d.otorgada_por, o.nombre_completo AS otorgante_nombre, d.desde, d.hasta,
                   d.revocada_en, d.revocada_por, d.motivo_revocacion,
                   CASE WHEN d.revocada_en IS NOT NULL THEN 'REVOCADA'
                        WHEN d.hasta IS NOT NULL AND d.hasta <= now() THEN 'VENCIDA'
                        ELSE 'VIGENTE' END AS estado
              FROM portal.delegacion d
              JOIN portal.miembro a ON a.bufete_id = d.bufete_id AND a.usuario_id = d.asistente_id
              JOIN portal.miembro o ON o.bufete_id = d.bufete_id AND o.usuario_id = d.otorgada_por
              JOIN portal.cliente c ON c.bufete_id = d.bufete_id AND c.cliente_id = d.cliente_id
              LEFT JOIN portal.expediente e ON e.bufete_id = d.bufete_id AND e.expediente_id = d.expediente_id
             WHERE d.bufete_id = :bufete AND d.cliente_id = :cliente
            """;

    private final JdbcClient jdbc;

    public DelegacionJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Existente> buscarNoRevocada(UUID bufeteId, UUID asistenteId, UUID clienteId, UUID expedienteId) {
        return jdbc.sql("""
                SELECT delegacion_id, (hasta IS NULL OR hasta > now()) AS vigente
                  FROM portal.delegacion
                 WHERE bufete_id = :bufete AND asistente_id = :asistente AND cliente_id = :cliente
                   AND COALESCE(expediente_id, '00000000-0000-0000-0000-000000000000'::uuid)
                       = COALESCE(CAST(:expediente AS uuid), '00000000-0000-0000-0000-000000000000'::uuid)
                   AND revocada_en IS NULL
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ASISTENTE, asistenteId)
                .param(P_CLIENTE, clienteId)
                .param(P_EXPEDIENTE, expedienteId)
                .query((rs, n) -> new Existente(rs.getObject("delegacion_id", UUID.class), rs.getBoolean("vigente")))
                .optional();
    }

    @Override
    public void insertar(Nueva n) {
        jdbc.sql("""
                INSERT INTO portal.delegacion (delegacion_id, bufete_id, asistente_id, cliente_id, expediente_id,
                                               permite_edicion, otorgada_por, hasta)
                VALUES (:id, :bufete, :asistente, :cliente, CAST(:expediente AS uuid), :edicion, :otorgante,
                        CAST(:hasta AS timestamptz))
            """)
                .param("id", n.id())
                .param(P_BUFETE, n.bufeteId())
                .param(P_ASISTENTE, n.asistenteId())
                .param(P_CLIENTE, n.clienteId())
                .param(P_EXPEDIENTE, n.expedienteId())
                .param("edicion", n.permiteEdicion())
                .param("otorgante", n.otorgadaPor())
                .param("hasta", n.hasta())
                .update();
    }

    @Override
    public int revocar(UUID bufeteId, UUID delegacionId, UUID actorId, String motivo) {
        return jdbc.sql("""
                UPDATE portal.delegacion
                   SET revocada_en = now(), revocada_por = :actor, motivo_revocacion = :motivo
                 WHERE bufete_id = :bufete AND delegacion_id = :id AND revocada_en IS NULL
            """)
                .param("actor", actorId)
                .param("motivo", motivo)
                .param(P_BUFETE, bufeteId)
                .param("id", delegacionId)
                .update();
    }

    @Override
    public List<DelegacionVista> listar(UUID bufeteId, UUID clienteId) {
        return jdbc.sql(SELECT_VISTA + " ORDER BY d.desde DESC, d.delegacion_id")
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .query(DelegacionJdbcRepo::mapear)
                .list();
    }

    @Override
    public Optional<DelegacionVista> buscar(UUID bufeteId, UUID clienteId, UUID delegacionId) {
        return jdbc.sql(SELECT_VISTA + " AND d.delegacion_id = :id")
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .param("id", delegacionId)
                .query(DelegacionJdbcRepo::mapear)
                .optional();
    }

    @Override
    public boolean delegadoPuedeEditar(UUID bufeteId, UUID clienteId, UUID usuarioId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM portal.delegacion d
                                WHERE d.bufete_id = :bufete AND d.cliente_id = :cliente AND d.asistente_id = :usuario
                                  AND d.expediente_id IS NULL AND d.permite_edicion AND d.revocada_en IS NULL
                                  AND d.desde <= now() AND (d.hasta IS NULL OR d.hasta > now()))
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .param("usuario", usuarioId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public Optional<UUID> responsableDeExpediente(UUID bufeteId, UUID clienteId, UUID expedienteId) {
        return jdbc.sql("""
                SELECT responsable_id FROM portal.expediente
                 WHERE bufete_id = :bufete AND cliente_id = :cliente AND expediente_id = :expediente
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .param(P_EXPEDIENTE, expedienteId)
                .query(UUID.class)
                .optional();
    }

    private static DelegacionVista mapear(ResultSet rs, int fila) throws SQLException {
        return new DelegacionVista(rs.getObject("delegacion_id", UUID.class), rs.getObject("asistente_id", UUID.class),
                rs.getString("asistente_nombre"), rs.getObject("cliente_id", UUID.class), rs.getString("cliente_nombre"),
                rs.getObject("expediente_id", UUID.class), rs.getString("expediente_codigo"),
                rs.getBoolean("permite_edicion"), rs.getObject("otorgada_por", UUID.class),
                rs.getString("otorgante_nombre"), rs.getObject("desde", OffsetDateTime.class),
                rs.getObject("hasta", OffsetDateTime.class), rs.getObject("revocada_en", OffsetDateTime.class),
                rs.getObject("revocada_por", UUID.class), rs.getString("motivo_revocacion"), rs.getString("estado"));
    }
}
