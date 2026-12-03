package pa.tramites.portal.equipo.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.equipo.dominio.Miembro;
import pa.tramites.portal.seguridad.Rol;

/** SQL parametrizado de integrantes. RLS por bufete se aplica ademas del filtro explicito por bufete_id. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class MiembroJdbcRepo implements MiembroRepositorio {
    private static final String P_BUFETE = "bufete";
    private static final String P_EMAIL = "email";


    private static final String SELECT = """
            SELECT m.usuario_id, m.email::text AS email, m.nombre_completo, m.activo, m.idoneidad_ref,
                   m.idoneidad_vigente_hasta,
                   (m.idoneidad_vigente_hasta IS NOT NULL AND m.idoneidad_vigente_hasta >= current_date) AS idoneidad_vigente,
                   m.mfa_activo, (m.bloqueado_hasta IS NOT NULL AND m.bloqueado_hasta > now()) AS bloqueado,
                   m.ultimo_acceso, m.revision,
                   COALESCE((SELECT string_agg(r.rol, ',' ORDER BY r.rol) FROM portal.miembro_rol r
                              WHERE r.usuario_id = m.usuario_id), '') AS roles
              FROM portal.miembro m
             WHERE m.bufete_id = :bufete""";

    private final JdbcClient jdbc;

    public MiembroJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Miembro> listar(UUID bufeteId, int pagina, int tamano) {
        return jdbc.sql(SELECT + " ORDER BY m.nombre_completo, m.usuario_id LIMIT :limite OFFSET :desplazamiento")
                .param(P_BUFETE, bufeteId)
                .param("limite", tamano)
                .param("desplazamiento", (long) pagina * tamano)
                .query(MiembroJdbcRepo::mapear)
                .list();
    }

    @Override
    public long contar(UUID bufeteId) {
        return jdbc.sql("SELECT count(*) FROM portal.miembro WHERE bufete_id = :bufete")
                .param(P_BUFETE, bufeteId)
                .query(Long.class)
                .single();
    }

    @Override
    public Optional<Miembro> buscar(UUID bufeteId, UUID id) {
        return jdbc.sql(SELECT + " AND m.usuario_id = :id")
                .param(P_BUFETE, bufeteId)
                .param("id", id)
                .query(MiembroJdbcRepo::mapear)
                .optional();
    }

    @Override
    public void insertar(UUID id, UUID bufeteId, String email, String nombre, String passwordHash) {
        jdbc.sql("""
                INSERT INTO portal.miembro (usuario_id, bufete_id, email, nombre_completo, password_hash)
                VALUES (:id, :bufete, CAST(:email AS citext), :nombre, :hash)""")
                .param("id", id)
                .param(P_BUFETE, bufeteId)
                .param(P_EMAIL, email)
                .param("nombre", nombre)
                .param("hash", passwordHash)
                .update();
    }

    @Override
    public void insertarRoles(UUID bufeteId, UUID usuarioId, Set<Rol> roles) {
        String[] nombres = roles.stream().map(Rol::name).sorted().toArray(String[]::new);
        jdbc.sql("""
                INSERT INTO portal.miembro_rol (usuario_id, bufete_id, rol)
                SELECT :id, :bufete, r FROM unnest(CAST(:roles AS text[])) AS r""")
                .param("id", usuarioId)
                .param(P_BUFETE, bufeteId)
                .param("roles", nombres)
                .update();
    }

    @Override
    public void borrarRoles(UUID bufeteId, UUID usuarioId) {
        jdbc.sql("DELETE FROM portal.miembro_rol WHERE bufete_id = :bufete AND usuario_id = :id")
                .param(P_BUFETE, bufeteId)
                .param("id", usuarioId)
                .update();
    }

    @Override
    public int tocarRevision(UUID bufeteId, UUID usuarioId, int revisionEsperada) {
        return jdbc.sql("""
                UPDATE portal.miembro SET revision = revision + 1
                 WHERE bufete_id = :bufete AND usuario_id = :id AND revision = :revision""")
                .param(P_BUFETE, bufeteId)
                .param("id", usuarioId)
                .param("revision", revisionEsperada)
                .update();
    }

    @Override
    public int actualizarActivo(UUID bufeteId, UUID usuarioId, boolean activo) {
        return jdbc.sql("""
                UPDATE portal.miembro SET activo = :activo, revision = revision + 1
                 WHERE bufete_id = :bufete AND usuario_id = :id AND activo <> :activo""")
                .param("activo", activo)
                .param(P_BUFETE, bufeteId)
                .param("id", usuarioId)
                .update();
    }

    @Override
    public int actualizarIdoneidad(UUID bufeteId, UUID usuarioId, String referencia, LocalDate vigenteHasta) {
        return jdbc.sql("""
                UPDATE portal.miembro SET idoneidad_ref = :ref, idoneidad_vigente_hasta = :hasta, revision = revision + 1
                 WHERE bufete_id = :bufete AND usuario_id = :id""")
                .param("ref", referencia)
                .param("hasta", vigenteHasta)
                .param(P_BUFETE, bufeteId)
                .param("id", usuarioId)
                .update();
    }

    @Override
    public int actualizarClave(UUID usuarioId, String passwordHash) {
        return jdbc.sql("UPDATE portal.miembro SET password_hash = :hash, revision = revision + 1 WHERE usuario_id = :id")
                .param("hash", passwordHash)
                .param("id", usuarioId)
                .update();
    }

    @Override
    public long contarAdministradoresActivosExcepto(UUID bufeteId, UUID usuarioId) {
        return jdbc.sql("""
                SELECT count(*) FROM portal.miembro m
                  JOIN portal.miembro_rol r ON r.usuario_id = m.usuario_id AND r.rol = 'ADMINISTRADOR'
                 WHERE m.bufete_id = :bufete AND m.activo AND m.usuario_id <> :id""")
                .param(P_BUFETE, bufeteId)
                .param("id", usuarioId)
                .query(Long.class)
                .single();
    }

    @Override
    public boolean existeEmail(UUID bufeteId, String email) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM portal.miembro WHERE bufete_id = :bufete AND email = CAST(:email AS citext))")
                .param(P_BUFETE, bufeteId)
                .param(P_EMAIL, email)
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean practicaIndividualConAbogado(UUID bufeteId) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM portal.bufete b
                      JOIN portal.miembro m ON m.bufete_id = b.bufete_id AND m.activo
                     WHERE b.bufete_id = :bufete AND b.tipo_organizacion = 'INDIVIDUAL'
                       AND EXISTS (SELECT 1 FROM portal.miembro_rol r WHERE r.usuario_id = m.usuario_id AND r.rol = 'ABOGADO')
                       AND NOT EXISTS (SELECT 1 FROM portal.miembro_rol r WHERE r.usuario_id = m.usuario_id AND r.rol = 'REVISOR'))""")
                .param(P_BUFETE, bufeteId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public List<Candidato> selector(UUID bufeteId, Rol rol, boolean soloIdoneos) {
        return jdbc.sql("""
                SELECT m.usuario_id, m.nombre_completo FROM portal.miembro m
                 WHERE m.bufete_id = :bufete AND m.activo
                   AND (CAST(:rol AS text) IS NULL OR EXISTS (SELECT 1 FROM portal.miembro_rol r
                         WHERE r.usuario_id = m.usuario_id AND r.rol = CAST(:rol AS text)))
                   AND (NOT :idoneos OR (m.idoneidad_vigente_hasta IS NOT NULL AND m.idoneidad_vigente_hasta >= portal.fn_hoy()))
                 ORDER BY m.nombre_completo, m.usuario_id""")
                .param(P_BUFETE, bufeteId)
                .param("rol", rol == null ? null : rol.name())
                .param("idoneos", soloIdoneos)
                .query((rs, n) -> new Candidato(rs.getObject("usuario_id", UUID.class), rs.getString("nombre_completo")))
                .list();
    }

    @Override
    public void exigirRestriccionesInmediatas() {
        jdbc.sql("SET CONSTRAINTS ALL IMMEDIATE").update();
    }

    private static Miembro mapear(ResultSet rs, int fila) throws SQLException {
        String roles = rs.getString("roles");
        List<Rol> lista = roles.isEmpty() ? List.of()
                : Arrays.stream(roles.split(",")).map(Rol::valueOf).collect(Collectors.toList());
        java.sql.Date hasta = rs.getDate("idoneidad_vigente_hasta");
        return new Miembro(rs.getObject("usuario_id", UUID.class), rs.getString(P_EMAIL),
                rs.getString("nombre_completo"), lista, rs.getBoolean("activo"), rs.getString("idoneidad_ref"),
                hasta == null ? null : hasta.toLocalDate(), rs.getBoolean("idoneidad_vigente"),
                rs.getBoolean("mfa_activo"), rs.getBoolean("bloqueado"), rs.getObject("ultimo_acceso", OffsetDateTime.class),
                rs.getInt("revision"));
    }
}
