package pa.tramites.portal.equipo.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.equipo.app.InvitacionRepositorio;
import pa.tramites.portal.equipo.dominio.EstadoInvitacion;
import pa.tramites.portal.equipo.dominio.InvitacionBufete;
import pa.tramites.portal.seguridad.Rol;

/** SQL parametrizado de invitaciones. El token nunca se guarda: solo su SHA-256. */
@Repository
public class InvitacionJdbcRepo implements InvitacionRepositorio {
    private static final String P_BUFETE = "bufete";
    private static final String P_EMAIL = "email";
    private static final String P_ROLES = "roles";


    private static final String SELECT = """
            SELECT i.invitacion_id, i.email::text AS email, i.roles,
                   CASE WHEN i.estado = 'PENDIENTE' AND i.expira_en <= now() THEN 'CADUCADA' ELSE i.estado END AS estado,
                   i.creada_en, i.expira_en, i.aceptada_en
              FROM portal.invitacion i
             WHERE i.bufete_id = :bufete""";

    private final JdbcClient jdbc;

    public InvitacionJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public OffsetDateTime insertar(UUID id, UUID bufeteId, String email, Set<Rol> roles, byte[] tokenHash,
                                   UUID creadaPor, UUID creadaPorProveedor, int diasValidez) {
        String[] nombres = roles.stream().map(Rol::name).sorted().toArray(String[]::new);
        return jdbc.sql("""
                INSERT INTO portal.invitacion (invitacion_id, bufete_id, email, roles, token_hash, expira_en,
                                               creada_por, creada_por_proveedor)
                VALUES (:id, :bufete, CAST(:email AS citext), CAST(:roles AS text[]), :hash,
                        now() + make_interval(days => :dias), CAST(:creadaPor AS uuid), CAST(:creadaPorProveedor AS uuid))
                RETURNING expira_en""")
                .param("id", id)
                .param(P_BUFETE, bufeteId)
                .param(P_EMAIL, email)
                .param(P_ROLES, nombres)
                .param("hash", tokenHash)
                .param("dias", diasValidez)
                .param("creadaPor", creadaPor == null ? null : creadaPor.toString())
                .param("creadaPorProveedor", creadaPorProveedor == null ? null : creadaPorProveedor.toString())
                .query(OffsetDateTime.class)
                .single();
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public List<InvitacionBufete> listar(UUID bufeteId) {
        return jdbc.sql(SELECT + " ORDER BY i.creada_en DESC, i.invitacion_id")
                .param(P_BUFETE, bufeteId)
                .query(InvitacionJdbcRepo::mapear)
                .list();
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Optional<InvitacionBufete> buscar(UUID bufeteId, UUID id) {
        return jdbc.sql(SELECT + " AND i.invitacion_id = :id")
                .param(P_BUFETE, bufeteId)
                .param("id", id)
                .query(InvitacionJdbcRepo::mapear)
                .optional();
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public boolean existePendiente(UUID bufeteId, String email) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM portal.invitacion
                                WHERE bufete_id = :bufete AND email = CAST(:email AS citext)
                                  AND estado = 'PENDIENTE' AND expira_en > now())""")
                .param(P_BUFETE, bufeteId)
                .param(P_EMAIL, email)
                .query(Boolean.class)
                .single();
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public int caducarVencidas(UUID bufeteId, String email) {
        return jdbc.sql("""
                UPDATE portal.invitacion SET estado = 'CADUCADA'
                 WHERE bufete_id = :bufete AND email = CAST(:email AS citext)
                   AND estado = 'PENDIENTE' AND expira_en <= now()""")
                .param(P_BUFETE, bufeteId)
                .param(P_EMAIL, email)
                .update();
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public int revocar(UUID bufeteId, UUID id) {
        return jdbc.sql("""
                UPDATE portal.invitacion SET estado = 'REVOCADA'
                 WHERE bufete_id = :bufete AND invitacion_id = :id AND estado = 'PENDIENTE'""")
                .param(P_BUFETE, bufeteId)
                .param("id", id)
                .update();
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public int reservarAceptacion(UUID bufeteId, UUID id) {
        return jdbc.sql("""
                UPDATE portal.invitacion SET estado = 'ACEPTADA', aceptada_en = now()
                 WHERE bufete_id = :bufete AND invitacion_id = :id AND estado = 'PENDIENTE' AND expira_en > now()""")
                .param(P_BUFETE, bufeteId)
                .param("id", id)
                .update();
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void vincularUsuario(UUID bufeteId, UUID id, UUID usuarioId) {
        jdbc.sql("UPDATE portal.invitacion SET usuario_id = :usuario WHERE bufete_id = :bufete AND invitacion_id = :id")
                .param("usuario", usuarioId)
                .param(P_BUFETE, bufeteId)
                .param("id", id)
                .update();
    }

    @Override
    public Optional<PorToken> buscarPorToken(byte[] tokenHash) {
        return jdbc.sql("SELECT * FROM portal.fn_invitacion_por_token(:hash)")
                .param("hash", tokenHash)
                .query((rs, n) -> new PorToken(rs.getObject("invitacion_id", UUID.class),
                        rs.getObject("bufete_id", UUID.class), rs.getString("razon_social"), rs.getString(P_EMAIL),
                        roles(rs.getArray(P_ROLES)), rs.getString("estado"), rs.getBoolean("vigente"),
                        rs.getObject("expira_en", OffsetDateTime.class)))
                .optional();
    }

    @Override
    public boolean emailEnUso(String email) {
        return jdbc.sql("SELECT portal.fn_email_en_uso(CAST(:email AS citext))")
                .param(P_EMAIL, email)
                .query(Boolean.class)
                .single();
    }

    private static InvitacionBufete mapear(ResultSet rs, int fila) throws SQLException {
        return new InvitacionBufete(rs.getObject("invitacion_id", UUID.class), rs.getString(P_EMAIL),
                roles(rs.getArray(P_ROLES)).stream().sorted().collect(Collectors.toList()),
                EstadoInvitacion.valueOf(rs.getString("estado")),
                rs.getObject("creada_en", OffsetDateTime.class), rs.getObject("expira_en", OffsetDateTime.class),
                rs.getObject("aceptada_en", OffsetDateTime.class));
    }

    private static Set<Rol> roles(java.sql.Array array) throws SQLException {
        String[] valores = (String[]) array.getArray();
        return Arrays.stream(valores).map(Rol::valueOf).collect(Collectors.toSet());
    }
}
