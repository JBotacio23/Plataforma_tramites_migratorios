package pa.tramites.portal.formularios.infra;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.expedientes.dominio.EstadoRequisito;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.formularios.app.FormularioRepositorio;
import pa.tramites.portal.formularios.dominio.FormularioVistas.FormularioFijado;
import pa.tramites.portal.formularios.dominio.FormularioVistas.VersionResumen;

/** SQL parametrizado de formularios: el JSON de datos se escribe con CAST(:datos AS jsonb), nunca concatenado. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class FormularioJdbcRepo implements FormularioRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_VERSION = "version";
    private static final String P_EXPEDIENTE = "expediente";
    private static final String P_REQUISITO = "requisito";

    private final JdbcClient jdbc;

    public FormularioJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<VersionTrabajo> versionActual(UUID bufeteId, UUID expedienteId) {
        return jdbc.sql("""
                SELECT v.version_id, v.numero, v.estado, v.revision, v.datos_revision, v.datos::text AS datos,
                       e.formulario_version_id, e.modalidad_id, m.codigo AS modalidad_codigo,
                       m.nombre AS modalidad_nombre, m.es_residencia, e.codigo AS expediente_codigo
                  FROM portal.expediente e
                  JOIN portal.expediente_version v ON v.bufete_id = e.bufete_id AND v.version_id = e.version_actual_id
                  JOIN catalogo.modalidad m ON m.modalidad_id = e.modalidad_id
                 WHERE e.bufete_id = :bufete AND e.expediente_id = :expediente
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_EXPEDIENTE, expedienteId)
                .query((rs, n) -> new VersionTrabajo(rs.getObject("version_id", UUID.class), rs.getInt("numero"),
                        EstadoVersion.valueOf(rs.getString("estado")), rs.getInt("revision"),
                        rs.getInt("datos_revision"), rs.getString("datos"),
                        rs.getObject("formulario_version_id", UUID.class), rs.getShort("modalidad_id"),
                        rs.getString("modalidad_codigo"), rs.getString("modalidad_nombre"),
                        rs.getBoolean("es_residencia"), rs.getString("expediente_codigo")))
                .optional();
    }

    @Override
    public List<RequisitoFila> requisitos(UUID bufeteId, UUID versionId) {
        return jdbc.sql("""
                SELECT requisito_id, requisito_def_id, aplica, estado, observacion
                  FROM portal.requisito_expediente WHERE bufete_id = :bufete AND version_id = :version
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .query((rs, n) -> new RequisitoFila(rs.getObject("requisito_id", UUID.class),
                        rs.getObject("requisito_def_id", UUID.class), rs.getBoolean("aplica"),
                        EstadoRequisito.valueOf(rs.getString("estado")), rs.getString("observacion")))
                .list();
    }

    @Override
    public int guardarDatos(UUID bufeteId, UUID versionId, String datosJson, boolean subirDatosRevision,
                            int revisionEsperada) {
        return jdbc.sql("""
                UPDATE portal.expediente_version
                   SET datos = CAST(:datos AS jsonb), datos_revision = datos_revision + :incremento,
                       revision = revision + 1
                 WHERE bufete_id = :bufete AND version_id = :version AND revision = :revision AND estado = 'BORRADOR'
            """)
                .param("datos", datosJson)
                .param("incremento", subirDatosRevision ? 1 : 0)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .param("revision", revisionEsperada)
                .update();
    }

    @Override
    public void registrarPreparador(UUID bufeteId, UUID versionId, UUID usuarioId) {
        jdbc.sql("""
                INSERT INTO portal.expediente_version_preparador (bufete_id, version_id, usuario_id)
                VALUES (:bufete, :version, :usuario) ON CONFLICT DO NOTHING
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .param("usuario", usuarioId)
                .update();
    }

    @Override
    public void fijarAplica(UUID bufeteId, UUID requisitoId, boolean aplica) {
        jdbc.sql("""
                UPDATE portal.requisito_expediente
                   SET aplica = :aplica, estado = CASE WHEN :aplica THEN 'SIN_EVIDENCIA' ELSE 'NO_APLICA' END
                 WHERE bufete_id = :bufete AND requisito_id = :requisito
            """)
                .param("aplica", aplica)
                .param(P_BUFETE, bufeteId)
                .param(P_REQUISITO, requisitoId)
                .update();
        jdbc.sql("SELECT portal.fn_recalcular_estado_requisito(:requisito)")
                .param(P_REQUISITO, requisitoId)
                .query((rs, n) -> 1)
                .list();
    }

    @Override
    public Optional<FormularioFijado> formularioFijado(UUID formularioVersionId) {
        return jdbc.sql("""
                SELECT formulario_version_id, numero, fuente, fecha_revision, a_validar
                  FROM catalogo.formulario_version WHERE formulario_version_id = :id
            """)
                .param("id", formularioVersionId)
                .query((rs, n) -> new FormularioFijado(rs.getObject("formulario_version_id", UUID.class),
                        rs.getInt("numero"), rs.getString("fuente"), rs.getObject("fecha_revision", LocalDate.class),
                        rs.getBoolean("a_validar")))
                .optional();
    }

    @Override
    public List<VersionResumen> versiones(UUID bufeteId, UUID expedienteId) {
        return jdbc.sql("""
                SELECT v.version_id, v.numero, v.estado, v.origen_version_id, o.numero AS origen_numero,
                       (e.version_actual_id = v.version_id) AS actual, v.creado_en, v.remitida_en, v.aprobada_en,
                       v.datos_revision, v.revision
                  FROM portal.expediente_version v
                  JOIN portal.expediente e ON e.bufete_id = v.bufete_id AND e.expediente_id = v.expediente_id
                  LEFT JOIN portal.expediente_version o ON o.bufete_id = v.bufete_id AND o.version_id = v.origen_version_id
                 WHERE v.bufete_id = :bufete AND v.expediente_id = :expediente
                 ORDER BY v.numero DESC
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_EXPEDIENTE, expedienteId)
                .query((rs, n) -> new VersionResumen(rs.getObject("version_id", UUID.class), rs.getInt("numero"),
                        EstadoVersion.valueOf(rs.getString("estado")), rs.getObject("origen_version_id", UUID.class),
                        (Integer) rs.getObject("origen_numero"), rs.getBoolean("actual"),
                        rs.getObject("creado_en", OffsetDateTime.class), rs.getObject("remitida_en", OffsetDateTime.class),
                        rs.getObject("aprobada_en", OffsetDateTime.class), rs.getInt("datos_revision"),
                        rs.getInt("revision")))
                .list();
    }
}
