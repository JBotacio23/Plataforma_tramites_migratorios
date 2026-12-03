package pa.tramites.portal.seguimiento.infra;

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
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Persona;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.seguimiento.app.SeguimientoRepositorio;
import pa.tramites.portal.seguimiento.dominio.SeguimientoVistas.ActuacionVista;
import pa.tramites.portal.seguimiento.dominio.TipoActuacion;

/** SQL parametrizado del seguimiento; los triggers de V15 validan transiciones, cronologia y poder (D04). */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class SeguimientoJdbcRepo implements SeguimientoRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_ID = "id";

    private static final String SELECT = """
            SELECT a.actuacion_id, a.tipo, a.fecha_efectiva, a.fecha_cita, a.referencia, a.detalle, a.requiere_subsanacion,
                   a.seguimiento_resultante, a.version_id, v.numero, a.representacion_id, a.registrada_por,
                   m.nombre_completo, a.registrada_en
              FROM portal.actuacion_snm a
              JOIN portal.expediente_version v ON v.bufete_id = a.bufete_id AND v.version_id = a.version_id
              JOIN portal.miembro m ON m.bufete_id = a.bufete_id AND m.usuario_id = a.registrada_por
            """;

    private final JdbcClient jdbc;

    public SeguimientoJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<BaseSeguimiento> base(UUID bufeteId, UUID expedienteId, boolean bloquear) {
        return jdbc.sql("""
                SELECT e.expediente_id, e.codigo, e.cliente_id, e.responsable_id, e.fase, e.seguimiento,
                       (e.cerrado_en IS NOT NULL) AS cerrado, e.revision, va.estado AS actual_estado,
                       e.version_actual_id,
                       ap.version_id AS aprobada, ap.aprobada_en,
                       (SELECT max(a.fecha_efectiva) FROM portal.actuacion_snm a
                         WHERE a.bufete_id = e.bufete_id AND a.expediente_id = e.expediente_id) AS ultima
                  FROM portal.expediente e
                  JOIN portal.expediente_version va ON va.bufete_id = e.bufete_id AND va.version_id = e.version_actual_id
                  LEFT JOIN LATERAL (SELECT x.version_id, x.aprobada_en FROM portal.expediente_version x
                                      WHERE x.bufete_id = e.bufete_id AND x.expediente_id = e.expediente_id
                                        AND x.estado = 'APROBADA'
                                      ORDER BY x.numero DESC LIMIT 1) ap ON true
                 WHERE e.bufete_id = :bufete AND e.expediente_id = :id
            """ + (bloquear ? " FOR UPDATE OF e" : ""))
                .param(P_BUFETE, bufeteId)
                .param(P_ID, expedienteId)
                .query((rs, n) -> new BaseSeguimiento(rs.getObject("expediente_id", UUID.class), rs.getString("codigo"),
                        rs.getObject("cliente_id", UUID.class), rs.getObject("responsable_id", UUID.class),
                        Fase.valueOf(rs.getString("fase")), Seguimiento.valueOf(rs.getString("seguimiento")),
                        rs.getBoolean("cerrado"), rs.getInt("revision"), rs.getObject("aprobada", UUID.class),
                        rs.getObject("version_actual_id", UUID.class), EstadoVersion.valueOf(rs.getString("actual_estado")),
                        rs.getObject("ultima", OffsetDateTime.class), rs.getObject("aprobada_en", OffsetDateTime.class)))
                .optional();
    }

    @Override
    public void insertar(Nueva n) {
        jdbc.sql("""
                INSERT INTO portal.actuacion_snm (actuacion_id, bufete_id, expediente_id, version_id, tipo, fecha_efectiva,
                       fecha_cita, referencia, detalle, representacion_id, requiere_subsanacion, registrada_por)
                VALUES (:id, :bufete, :expediente, :version, :tipo, :fecha, CAST(:cita AS timestamptz),
                        CAST(:referencia AS text), CAST(:detalle AS text), CAST(:representacion AS uuid), :subsanacion, :por)
            """)
                .param(P_ID, n.id())
                .param(P_BUFETE, n.bufeteId())
                .param("expediente", n.expedienteId())
                .param("version", n.versionId())
                .param("tipo", n.tipo().name())
                .param("fecha", n.fechaEfectiva())
                .param("cita", n.fechaCita())
                .param("referencia", n.referencia())
                .param("detalle", n.detalle())
                .param("representacion", n.representacionId())
                .param("subsanacion", n.requiereSubsanacion())
                .param("por", n.registradaPor())
                .update();
    }

    @Override
    public Optional<ActuacionVista> buscar(UUID bufeteId, UUID actuacionId) {
        return jdbc.sql(SELECT + " WHERE a.bufete_id = :bufete AND a.actuacion_id = :id")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, actuacionId)
                .query(SeguimientoJdbcRepo::vista)
                .optional();
    }

    @Override
    public List<ActuacionVista> actuaciones(UUID bufeteId, UUID expedienteId) {
        return jdbc.sql(SELECT + " WHERE a.bufete_id = :bufete AND a.expediente_id = :id "
                + " ORDER BY a.fecha_efectiva, a.registrada_en, a.actuacion_id")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, expedienteId)
                .query(SeguimientoJdbcRepo::vista)
                .list();
    }

    @Override
    public boolean subsanacionSolicitada(UUID bufeteId, UUID expedienteId) {
        return Boolean.TRUE.equals(jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM portal.actuacion_snm a
                     WHERE a.bufete_id = :bufete AND a.expediente_id = :id AND a.tipo = 'NOTIFICACION' AND a.requiere_subsanacion
                       AND NOT EXISTS (SELECT 1 FROM portal.expediente_version v
                                        WHERE v.bufete_id = a.bufete_id AND v.expediente_id = a.expediente_id
                                          AND v.creado_en > a.registrada_en))
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, expedienteId)
                .query(Boolean.class)
                .single());
    }

    private static ActuacionVista vista(ResultSet rs, int fila) throws SQLException {
        TipoActuacion tipo = TipoActuacion.valueOf(rs.getString("tipo"));
        return new ActuacionVista(rs.getObject("actuacion_id", UUID.class), tipo, tipo.etiqueta(),
                rs.getObject("fecha_efectiva", OffsetDateTime.class), rs.getObject("fecha_cita", OffsetDateTime.class),
                rs.getString("referencia"), rs.getString("detalle"), rs.getBoolean("requiere_subsanacion"),
                Seguimiento.valueOf(rs.getString("seguimiento_resultante")), rs.getObject("version_id", UUID.class),
                rs.getInt("numero"), rs.getObject("representacion_id", UUID.class),
                new Persona(rs.getObject("registrada_por", UUID.class), rs.getString("nombre_completo")),
                rs.getObject("registrada_en", OffsetDateTime.class));
    }
}
