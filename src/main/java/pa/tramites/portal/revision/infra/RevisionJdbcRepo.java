package pa.tramites.portal.revision.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.documentos.dominio.EstadoAdjunto;
import pa.tramites.portal.expedientes.dominio.EstadoRequisito;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Persona;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.expedientes.dominio.TipoHito;
import pa.tramites.portal.revision.app.RevisionRepositorio;
import pa.tramites.portal.revision.dominio.PreflightEvaluador.FilaDocumento;
import pa.tramites.portal.revision.dominio.RevisionVistas.BandejaItem;
import pa.tramites.portal.revision.dominio.RevisionVistas.DecisionVista;
import pa.tramites.portal.revision.dominio.TipoDecisionRevision;

/** SQL parametrizado de la revision y la subsanacion; la RLS y los triggers D05 de la BD vigilan cada escritura. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class RevisionJdbcRepo implements RevisionRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_VERSION = "version";
    private static final String P_EXPEDIENTE = "expediente";
    private static final String P_ID = "id";
    private static final String P_POR = "por";
    private static final String P_LIMITE = "limite";
    private static final String P_DESPLAZAMIENTO = "desplazamiento";

    private final JdbcClient jdbc;

    public RevisionJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<BaseRevision> base(UUID bufeteId, UUID expedienteId, boolean bloquear) {
        return jdbc.sql("""
                SELECT e.expediente_id, e.codigo, e.cliente_id, c.nombres || ' ' || c.apellidos AS cliente_nombre,
                       e.responsable_id, e.revisor_id, e.fase, e.seguimiento, (e.cerrado_en IS NOT NULL) AS cerrado,
                       e.revision, v.version_id, v.numero, v.estado AS version_estado, v.revision AS version_revision,
                       v.datos_revision, v.contenido_hash, (b.modo = 'DEMOSTRACION') AS demo
                  FROM portal.expediente e
                  JOIN portal.cliente c ON c.bufete_id = e.bufete_id AND c.cliente_id = e.cliente_id
                  JOIN portal.expediente_version v ON v.bufete_id = e.bufete_id AND v.version_id = e.version_actual_id
                  JOIN portal.bufete b ON b.bufete_id = e.bufete_id
                 WHERE e.bufete_id = :bufete AND e.expediente_id = :id
            """ + (bloquear ? " FOR UPDATE OF e" : ""))
                .param(P_BUFETE, bufeteId)
                .param(P_ID, expedienteId)
                .query((rs, n) -> new BaseRevision(rs.getObject("expediente_id", UUID.class), rs.getString("codigo"),
                        rs.getObject("cliente_id", UUID.class), rs.getString("cliente_nombre"),
                        rs.getObject("responsable_id", UUID.class), rs.getObject("revisor_id", UUID.class),
                        Fase.valueOf(rs.getString("fase")), Seguimiento.valueOf(rs.getString("seguimiento")),
                        rs.getBoolean("cerrado"), rs.getInt("revision"), rs.getObject("version_id", UUID.class),
                        rs.getInt("numero"), EstadoVersion.valueOf(rs.getString("version_estado")),
                        rs.getInt("version_revision"), rs.getInt("datos_revision"), rs.getBytes("contenido_hash"),
                        rs.getBoolean("demo")))
                .optional();
    }

    @Override
    public Set<UUID> preparadores(UUID bufeteId, UUID versionId) {
        return new HashSet<>(jdbc.sql("SELECT usuario_id FROM portal.expediente_version_preparador "
                + " WHERE bufete_id = :bufete AND version_id = :version")
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .query(UUID.class)
                .list());
    }

    @Override
    public List<String> lineasAdjuntos(UUID bufeteId, UUID versionId) {
        return jdbc.sql("""
                SELECT rd.codigo || ':' || encode(d.sha256, 'hex')
                  FROM portal.adjunto a
                  JOIN portal.requisito_expediente re ON re.bufete_id = a.bufete_id AND re.requisito_id = a.requisito_id
                  JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
                  JOIN portal.documento d ON d.bufete_id = a.bufete_id AND d.documento_id = a.documento_id
                 WHERE a.bufete_id = :bufete AND a.version_id = :version AND a.estado <> 'RETIRADO'
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .query(String.class)
                .list();
    }

    @Override
    public List<String> lineasComprobaciones(UUID bufeteId, UUID versionId) {
        return jdbc.sql("""
                SELECT rd.codigo || ':' || c.estado || ':' || c.origen || ':' || encode(c.parametros_hash, 'hex')
                  FROM portal.consulta_externa c
                  JOIN portal.requisito_expediente re ON re.bufete_id = c.bufete_id AND re.requisito_id = c.requisito_id
                  JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
                 WHERE c.bufete_id = :bufete AND c.version_id = :version AND c.vigente
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .query(String.class)
                .list();
    }

    @Override
    public List<FilaDocumento> filasDocumentos(UUID bufeteId, UUID versionId) {
        return jdbc.sql("""
                SELECT re.requisito_id, rd.codigo, rd.nombre, rd.obligatorio, re.aplica, a.estado AS adj_estado,
                       d.estado_seguridad,
                       (rd.exige_vigencia OR COALESCE(tdr.exige_vigencia, false)) AS exige_vigencia,
                       portal.fn_vence_efectivo(d.vence_en, d.emitido_en, td.vigencia_meses) AS vence
                  FROM portal.requisito_expediente re
                  JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id AND rd.tipo = 'DOCUMENTO'
                  LEFT JOIN catalogo.tipo_documento tdr ON tdr.tipo_documento_id = rd.tipo_documento_id
                  LEFT JOIN portal.adjunto a ON a.bufete_id = re.bufete_id AND a.requisito_id = re.requisito_id
                                            AND a.estado <> 'RETIRADO'
                  LEFT JOIN portal.documento d ON d.bufete_id = a.bufete_id AND d.documento_id = a.documento_id
                  LEFT JOIN catalogo.tipo_documento td ON td.tipo_documento_id = d.tipo_documento_id
                 WHERE re.bufete_id = :bufete AND re.version_id = :version
                 ORDER BY rd.orden, rd.codigo
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .query((rs, n) -> new FilaDocumento(rs.getObject("requisito_id", UUID.class), rs.getString("codigo"),
                        rs.getString("nombre"), rs.getBoolean("obligatorio"), rs.getBoolean("aplica"),
                        rs.getString("adj_estado"), rs.getString("estado_seguridad"), rs.getBoolean("exige_vigencia"),
                        rs.getObject("vence", LocalDate.class)))
                .list();
    }

    @Override
    public int remitirVersion(UUID bufeteId, UUID versionId, byte[] hash, UUID por, int revisionVersion) {
        return jdbc.sql("""
                UPDATE portal.expediente_version
                   SET estado = 'REMITIDA', contenido_hash = :hash, remitida_en = now(), remitida_por = :por,
                       revision = revision + 1
                 WHERE bufete_id = :bufete AND version_id = :version AND estado = 'BORRADOR' AND revision = :revision
            """)
                .param("hash", hash)
                .param(P_POR, por)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .param("revision", revisionVersion)
                .update();
    }

    @Override
    public int fijarFase(UUID bufeteId, UUID expedienteId, Fase fase, int revision) {
        return jdbc.sql("""
                UPDATE portal.expediente SET fase = :fase, revision = revision + 1
                 WHERE bufete_id = :bufete AND expediente_id = :id AND revision = :revision
            """)
                .param("fase", fase.name())
                .param(P_BUFETE, bufeteId)
                .param(P_ID, expedienteId)
                .param("revision", revision)
                .update();
    }

    @Override
    public void hito(UUID bufeteId, UUID expedienteId, UUID versionId, TipoHito tipo) {
        jdbc.sql("INSERT INTO portal.expediente_hito (bufete_id, expediente_id, version_id, tipo) "
                + " VALUES (:bufete, :expediente, :version, :tipo)")
                .param(P_BUFETE, bufeteId)
                .param(P_EXPEDIENTE, expedienteId)
                .param(P_VERSION, versionId)
                .param("tipo", tipo.name())
                .update();
    }

    @Override
    public UUID insertarDecision(UUID bufeteId, UUID expedienteId, UUID versionId, TipoDecisionRevision tipo,
                                 UUID requisitoId, UUID adjuntoId, UUID revisor, String motivo, byte[] evidenciaHash) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO portal.decision_revision (decision_id, bufete_id, expediente_id, version_id, tipo, requisito_id,
                       adjunto_id, revisor_id, motivo, evidencia_hash)
                VALUES (:id, :bufete, :expediente, :version, :tipo, CAST(:requisito AS uuid), CAST(:adjunto AS uuid),
                        :revisor, CAST(:motivo AS text), :evidencia)
            """)
                .param(P_ID, id)
                .param(P_BUFETE, bufeteId)
                .param(P_EXPEDIENTE, expedienteId)
                .param(P_VERSION, versionId)
                .param("tipo", tipo.name())
                .param("requisito", requisitoId)
                .param("adjunto", adjuntoId)
                .param("revisor", revisor)
                .param("motivo", motivo)
                .param("evidencia", evidenciaHash)
                .update();
        return id;
    }

    @Override
    public int marcarAprobada(UUID bufeteId, UUID versionId, UUID por, boolean demostracion) {
        return jdbc.sql("""
                UPDATE portal.expediente_version
                   SET estado = 'APROBADA', aprobada_en = now(), aprobada_por = :por, aprobacion_demostracion = :demo,
                       revision = revision + 1
                 WHERE bufete_id = :bufete AND version_id = :version AND estado = 'REMITIDA'
            """)
                .param(P_POR, por)
                .param("demo", demostracion)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .update();
    }

    @Override
    public int marcarObservada(UUID bufeteId, UUID versionId) {
        return jdbc.sql("""
                UPDATE portal.expediente_version SET estado = 'OBSERVADA', revision = revision + 1
                 WHERE bufete_id = :bufete AND version_id = :version AND estado = 'REMITIDA'
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .update();
    }

    @Override
    public int revisarAdjunto(UUID bufeteId, UUID adjuntoId, EstadoAdjunto nuevo, UUID por, String observacion) {
        return jdbc.sql("""
                UPDATE portal.adjunto
                   SET estado = :estado, observacion = CAST(:observacion AS text), revisado_por = :por, revisado_en = now()
                 WHERE bufete_id = :bufete AND adjunto_id = :id
            """)
                .param("estado", nuevo.name())
                .param("observacion", observacion)
                .param(P_POR, por)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, adjuntoId)
                .update();
    }

    @Override
    public Optional<EstadoRequisito> estadoRequisito(UUID bufeteId, UUID requisitoId) {
        return jdbc.sql("SELECT estado FROM portal.requisito_expediente WHERE bufete_id = :bufete AND requisito_id = :id")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, requisitoId)
                .query((rs, n) -> EstadoRequisito.valueOf(rs.getString("estado")))
                .optional();
    }

    @Override
    public List<DecisionVista> decisiones(UUID bufeteId, UUID expedienteId) {
        return jdbc.sql("""
                SELECT d.decision_id, d.tipo, d.version_id, v.numero, d.requisito_id, rd.codigo AS req_codigo, d.adjunto_id,
                       d.revisor_id, m.nombre_completo, d.motivo, encode(d.evidencia_hash, 'hex') AS evidencia, d.creado_en
                  FROM portal.decision_revision d
                  JOIN portal.expediente_version v ON v.bufete_id = d.bufete_id AND v.version_id = d.version_id
                  JOIN portal.miembro m ON m.bufete_id = d.bufete_id AND m.usuario_id = d.revisor_id
                  LEFT JOIN portal.requisito_expediente re ON re.bufete_id = d.bufete_id AND re.requisito_id = d.requisito_id
                  LEFT JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
                 WHERE d.bufete_id = :bufete AND d.expediente_id = :expediente
                 ORDER BY d.creado_en DESC, d.decision_id
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_EXPEDIENTE, expedienteId)
                .query((rs, n) -> new DecisionVista(rs.getObject("decision_id", UUID.class),
                        TipoDecisionRevision.valueOf(rs.getString("tipo")), rs.getObject("version_id", UUID.class),
                        rs.getInt("numero"), rs.getObject("requisito_id", UUID.class), rs.getString("req_codigo"),
                        rs.getObject("adjunto_id", UUID.class),
                        new Persona(rs.getObject("revisor_id", UUID.class), rs.getString("nombre_completo")),
                        rs.getString("motivo"), rs.getString("evidencia"), rs.getObject("creado_en", OffsetDateTime.class)))
                .list();
    }

    private static final String FROM_BANDEJA = """
              FROM portal.expediente e
              JOIN portal.expediente_version v ON v.bufete_id = e.bufete_id AND v.version_id = e.version_actual_id
                                              AND v.estado = 'REMITIDA'
              JOIN portal.cliente c ON c.bufete_id = e.bufete_id AND c.cliente_id = e.cliente_id
              JOIN catalogo.modalidad m ON m.modalidad_id = e.modalidad_id
              JOIN portal.miembro r ON r.bufete_id = e.bufete_id AND r.usuario_id = e.responsable_id
             WHERE e.bufete_id = :bufete AND e.revisor_id = portal.ctx_usuario() AND e.cerrado_en IS NULL
               AND portal.fn_nivel_expediente(e.expediente_id) IS NOT NULL
            """;

    @Override
    public List<BandejaItem> bandeja(UUID bufeteId, int pagina, int tamano) {
        return jdbc.sql("""
                SELECT e.expediente_id, e.codigo, e.cliente_id, c.nombres || ' ' || c.apellidos AS cliente_nombre,
                       m.codigo AS modalidad_codigo, m.nombre AS modalidad_nombre, v.version_id, v.numero,
                       (v.origen_version_id IS NOT NULL) AS es_subsanacion, v.remitida_en, e.responsable_id,
                       r.nombre_completo AS responsable_nombre,
                       (SELECT count(*) FROM portal.adjunto a WHERE a.bufete_id = v.bufete_id AND a.version_id = v.version_id
                           AND a.estado = 'EN_REVISION')::int AS pendientes,
                       (SELECT count(*) FROM portal.adjunto a WHERE a.bufete_id = v.bufete_id AND a.version_id = v.version_id
                           AND a.estado <> 'RETIRADO')::int AS total,
                       e.vence_en, (e.vence_en IS NOT NULL AND e.vence_en < portal.fn_hoy()) AS vencido, e.revision
                """ + FROM_BANDEJA + """

                 ORDER BY v.remitida_en ASC, e.expediente_id
                 LIMIT :limite OFFSET :desplazamiento
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_LIMITE, tamano)
                .param(P_DESPLAZAMIENTO, (long) pagina * tamano)
                .query(RevisionJdbcRepo::bandejaItem)
                .list();
    }

    @Override
    public long contarBandeja(UUID bufeteId) {
        return jdbc.sql("SELECT count(*) " + FROM_BANDEJA).param(P_BUFETE, bufeteId).query(Long.class).single();
    }

    private static BandejaItem bandejaItem(ResultSet rs, int fila) throws SQLException {
        return new BandejaItem(rs.getObject("expediente_id", UUID.class), rs.getString("codigo"),
                rs.getObject("cliente_id", UUID.class), rs.getString("cliente_nombre"), rs.getString("modalidad_codigo"),
                rs.getString("modalidad_nombre"), rs.getObject("version_id", UUID.class), rs.getInt("numero"),
                rs.getBoolean("es_subsanacion"), rs.getObject("remitida_en", OffsetDateTime.class),
                new Persona(rs.getObject("responsable_id", UUID.class), rs.getString("responsable_nombre")),
                rs.getInt("pendientes"), rs.getInt("total"), rs.getObject("vence_en", LocalDate.class),
                rs.getBoolean("vencido"), rs.getInt("revision"));
    }

    // ===== subsanacion =====

    @Override
    public int superarVersion(UUID bufeteId, UUID versionId) {
        return jdbc.sql("UPDATE portal.expediente_version SET estado = 'SUPERADA', revision = revision + 1 "
                + " WHERE bufete_id = :bufete AND version_id = :version AND estado = 'OBSERVADA'")
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .update();
    }

    @Override
    public int crearVersionSubsanacion(UUID bufeteId, UUID origenVersionId, UUID nuevaVersionId) {
        int numero = jdbc.sql("""
                INSERT INTO portal.expediente_version (version_id, bufete_id, expediente_id, numero, estado,
                       origen_version_id, datos, datos_revision)
                SELECT :nueva, o.bufete_id, o.expediente_id,
                       (SELECT max(x.numero) + 1 FROM portal.expediente_version x
                         WHERE x.bufete_id = o.bufete_id AND x.expediente_id = o.expediente_id),
                       'BORRADOR', o.version_id, o.datos, o.datos_revision
                  FROM portal.expediente_version o WHERE o.bufete_id = :bufete AND o.version_id = :origen
                RETURNING numero
            """)
                .param("nueva", nuevaVersionId)
                .param("origen", origenVersionId)
                .param(P_BUFETE, bufeteId)
                .query(Integer.class)
                .single();
        jdbc.sql("""
                INSERT INTO portal.requisito_expediente (bufete_id, version_id, requisito_def_id, aplica, estado)
                SELECT o.bufete_id, :nueva, o.requisito_def_id, o.aplica,
                       CASE WHEN o.aplica THEN 'SIN_EVIDENCIA' ELSE 'NO_APLICA' END
                  FROM portal.requisito_expediente o WHERE o.bufete_id = :bufete AND o.version_id = :origen
            """)
                .param("nueva", nuevaVersionId)
                .param("origen", origenVersionId)
                .param(P_BUFETE, bufeteId)
                .update();
        return numero;
    }

    @Override
    public int copiarAdjuntos(UUID bufeteId, UUID origen, UUID nueva, UUID por) {
        return jdbc.sql("""
                INSERT INTO portal.adjunto (bufete_id, version_id, requisito_id, documento_id, origen, creado_por)
                SELECT a.bufete_id, :nueva, rn.requisito_id, a.documento_id, 'REUTILIZADO', :por
                  FROM portal.adjunto a
                  JOIN portal.requisito_expediente ro ON ro.bufete_id = a.bufete_id AND ro.requisito_id = a.requisito_id
                  JOIN portal.requisito_expediente rn ON rn.bufete_id = a.bufete_id AND rn.version_id = :nueva
                                                    AND rn.requisito_def_id = ro.requisito_def_id AND rn.aplica
                  JOIN portal.documento d ON d.bufete_id = a.bufete_id AND d.documento_id = a.documento_id
                 WHERE a.bufete_id = :bufete AND a.version_id = :origen AND a.estado IN ('ACEPTADO', 'EN_REVISION')
                   AND d.estado_seguridad <> 'RECHAZADO'
            """)
                .param("nueva", nueva)
                .param("origen", origen)
                .param(P_POR, por)
                .param(P_BUFETE, bufeteId)
                .update();
    }

    @Override
    public int apuntarVersionActual(UUID bufeteId, UUID expedienteId, UUID versionId) {
        return jdbc.sql("UPDATE portal.expediente SET version_actual_id = :version "
                + " WHERE bufete_id = :bufete AND expediente_id = :id")
                .param(P_VERSION, versionId)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, expedienteId)
                .update();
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
}
