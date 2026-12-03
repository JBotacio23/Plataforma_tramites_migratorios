package pa.tramites.portal.notificaciones.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.notificaciones.app.NotificacionRepositorio;
import pa.tramites.portal.notificaciones.dominio.Aviso;
import pa.tramites.portal.notificaciones.dominio.Contadores;
import pa.tramites.portal.notificaciones.dominio.Notificacion;
import pa.tramites.portal.notificaciones.dominio.TipoNotificacion;

/** SQL parametrizado de avisos. RLS por bufete + filtro explicito por usuario. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class NotificacionJdbcRepo implements NotificacionRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_USUARIO = "usuario";

    private static final String FILTRO = """
             WHERE n.bufete_id = :bufete AND n.usuario_id = :usuario
               AND (NOT :soloNoLeidas OR n.leida_en IS NULL)
            """;

    private final JdbcClient jdbc;

    public NotificacionJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertar(Aviso a) {
        return jdbc.sql("""
                INSERT INTO portal.notificacion (bufete_id, usuario_id, tipo, titulo, cuerpo, ref_tipo, ref_id, clave_dedup)
                VALUES (:bufete, :usuario, :tipo, :titulo, :cuerpo, :refTipo, :refId, :clave)
                ON CONFLICT (usuario_id, clave_dedup) DO NOTHING
            """)
                .param(P_BUFETE, a.bufeteId())
                .param(P_USUARIO, a.destinatario())
                .param("tipo", a.tipo().name())
                .param("titulo", a.titulo())
                .param("cuerpo", a.cuerpo())
                .param("refTipo", a.refTipo())
                .param("refId", a.refId())
                .param("clave", a.claveDedup())
                .update() > 0;
    }

    @Override
    public List<Notificacion> listar(UUID bufeteId, UUID usuarioId, boolean soloNoLeidas, int pagina, int tamano) {
        return jdbc.sql("""
                SELECT n.notificacion_id, n.tipo, n.titulo, n.cuerpo, n.ref_tipo, n.ref_id, n.leida_en, n.creada_en
                  FROM portal.notificacion n
            """ + FILTRO + """
                 ORDER BY n.creada_en DESC, n.notificacion_id
                 LIMIT :limite OFFSET :desplazamiento
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_USUARIO, usuarioId)
                .param("soloNoLeidas", soloNoLeidas)
                .param("limite", tamano)
                .param("desplazamiento", (long) pagina * tamano)
                .query(NotificacionJdbcRepo::mapear)
                .list();
    }

    @Override
    public long contar(UUID bufeteId, UUID usuarioId, boolean soloNoLeidas) {
        return jdbc.sql("SELECT count(*) FROM portal.notificacion n" + FILTRO)
                .param(P_BUFETE, bufeteId)
                .param(P_USUARIO, usuarioId)
                .param("soloNoLeidas", soloNoLeidas)
                .query(Long.class)
                .single();
    }

    @Override
    public int marcarLeida(UUID bufeteId, UUID usuarioId, UUID id) {
        return jdbc.sql("""
                UPDATE portal.notificacion SET leida_en = now()
                 WHERE bufete_id = :bufete AND usuario_id = :usuario AND notificacion_id = :id AND leida_en IS NULL
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_USUARIO, usuarioId)
                .param("id", id)
                .update();
    }

    @Override
    public boolean existe(UUID bufeteId, UUID usuarioId, UUID id) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM portal.notificacion
                                WHERE bufete_id = :bufete AND usuario_id = :usuario AND notificacion_id = :id)
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_USUARIO, usuarioId)
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    @Override
    public int marcarTodas(UUID bufeteId, UUID usuarioId) {
        return jdbc.sql("""
                UPDATE portal.notificacion SET leida_en = now()
                 WHERE bufete_id = :bufete AND usuario_id = :usuario AND leida_en IS NULL
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_USUARIO, usuarioId)
                .update();
    }

    @Override
    public Contadores contadores(UUID bufeteId, UUID usuarioId) {
        return jdbc.sql("""
                SELECT (SELECT count(*) FROM portal.notificacion n
                         WHERE n.bufete_id = :bufete AND n.usuario_id = :usuario AND n.leida_en IS NULL) AS no_leidas,
                       (SELECT count(*) FROM portal.expediente e
                         WHERE e.bufete_id = :bufete AND e.cerrado_en IS NULL AND e.vence_en < portal.fn_hoy()
                           AND portal.fn_nivel_expediente(e.expediente_id) IS NOT NULL) AS vencidos,
                       (SELECT count(*) FROM portal.expediente e
                         WHERE e.bufete_id = :bufete AND e.fase = 'EN_REVISION_INTERNA'
                           AND portal.fn_nivel_expediente(e.expediente_id) IS NOT NULL) AS en_revision
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_USUARIO, usuarioId)
                .query((rs, n) -> new Contadores(rs.getLong("no_leidas"), rs.getLong("vencidos"), rs.getLong("en_revision")))
                .single();
    }

    @Override
    public int generarAlertasPlazo(UUID bufeteId, int umbralDias) {
        return jdbc.sql("""
                INSERT INTO portal.notificacion (bufete_id, usuario_id, tipo, titulo, cuerpo, ref_tipo, ref_id, clave_dedup)
                SELECT d.bufete_id, d.usuario_id, 'PLAZO_CERCANO',
                       'Plazo cercano: ' || d.codigo,
                       'Vence el ' || to_char(d.vence_en, 'YYYY-MM-DD') || ' (' || (d.vence_en - portal.fn_hoy())
                           || ' día(s)). Motivo: ' || d.vence_motivo,
                       'EXPEDIENTE', d.expediente_id,
                       'PLAZO:' || d.expediente_id || ':' || to_char(d.vence_en, 'YYYY-MM-DD')
                  FROM (SELECT e.bufete_id, e.expediente_id, e.codigo, e.vence_en, e.vence_motivo, e.responsable_id AS usuario_id
                          FROM portal.expediente e
                         WHERE e.bufete_id = :bufete AND e.cerrado_en IS NULL AND e.vence_en IS NOT NULL
                           AND e.vence_en BETWEEN portal.fn_hoy() AND portal.fn_hoy() + CAST(:umbral AS int)
                        UNION
                        SELECT e.bufete_id, e.expediente_id, e.codigo, e.vence_en, e.vence_motivo, c.abogado_titular_id
                          FROM portal.expediente e
                          JOIN portal.cliente c ON c.bufete_id = e.bufete_id AND c.cliente_id = e.cliente_id
                         WHERE e.bufete_id = :bufete AND e.cerrado_en IS NULL AND e.vence_en IS NOT NULL
                           AND e.vence_en BETWEEN portal.fn_hoy() AND portal.fn_hoy() + CAST(:umbral AS int)) d
                ON CONFLICT (usuario_id, clave_dedup) DO NOTHING
            """)
                .param(P_BUFETE, bufeteId)
                .param("umbral", umbralDias)
                .update();
    }

    private static Notificacion mapear(ResultSet rs, int fila) throws SQLException {
        OffsetDateTime leida = rs.getObject("leida_en", OffsetDateTime.class);
        return new Notificacion(rs.getObject("notificacion_id", UUID.class), TipoNotificacion.valueOf(rs.getString("tipo")),
                rs.getString("titulo"), rs.getString("cuerpo"), rs.getString("ref_tipo"), rs.getObject("ref_id", UUID.class),
                leida != null, leida, rs.getObject("creada_en", OffsetDateTime.class));
    }
}
