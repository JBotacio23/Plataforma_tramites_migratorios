package pa.tramites.portal.documentos.infra;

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
import pa.tramites.portal.documentos.app.AdjuntoRepositorio;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.AdjuntoVista;
import pa.tramites.portal.documentos.dominio.EstadoAdjunto;
import pa.tramites.portal.documentos.dominio.EstadoSeguridad;
import pa.tramites.portal.documentos.dominio.OrigenAdjunto;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Persona;

/** SQL parametrizado de adjuntos: visibilidad por {@code fn_nivel_expediente}; sin concatenar valores del cliente. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class AdjuntoJdbcRepo implements AdjuntoRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_REQUISITO = "requisito";
    private static final String P_ID = "id";
    private static final String P_VERSION = "version";
    private static final String P_DOCUMENTO = "documento";
    private static final String COL_VERSION_ESTADO = "version_estado";
    private static final String COL_DOCUMENTO_ID = "documento_id";
    private static final String COL_CLIENTE_ID = "cliente_id";

    private static final String SELECT = """
            SELECT a.adjunto_id, e.expediente_id, a.version_id, a.requisito_id, rd.codigo AS req_codigo,
                   rd.nombre AS req_nombre, a.documento_id, a.estado, a.coincide, a.origen, a.reemplaza_adjunto_id,
                   a.observacion, d.estado_seguridad,
                   COALESCE(portal.fn_vence_efectivo(d.vence_en, d.emitido_en, td.vigencia_meses) < portal.fn_hoy(), false)
                       AS vencido,
                   (NOT re.aplica AND a.estado <> 'RETIRADO') AS dejo_de_aplicar,
                   d.nombre_original, d.mime_detectado, d.tamano_bytes, encode(d.sha256, 'hex') AS sha256, d.emitido_en,
                   d.vence_en, d.version_doc, a.creado_por, m.nombre_completo AS creado_nombre, a.creado_en,
                   a.retirado_en, v.estado AS version_estado, e.cliente_id, d.tipo_documento_id,
                   (rd.exige_vigencia OR td.exige_vigencia) AS exige_vigencia
              FROM portal.adjunto a
              JOIN portal.documento d ON d.bufete_id = a.bufete_id AND d.documento_id = a.documento_id
              JOIN catalogo.tipo_documento td ON td.tipo_documento_id = d.tipo_documento_id
              JOIN portal.expediente_version v ON v.bufete_id = a.bufete_id AND v.version_id = a.version_id
              JOIN portal.expediente e ON e.bufete_id = v.bufete_id AND e.expediente_id = v.expediente_id
              JOIN portal.requisito_expediente re ON re.bufete_id = a.bufete_id AND re.requisito_id = a.requisito_id
              JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
              JOIN portal.miembro m ON m.bufete_id = a.bufete_id AND m.usuario_id = a.creado_por
            """;

    private static final String SELECT_REQUISITO = """
            SELECT re.requisito_id, v.version_id, v.numero, v.estado AS version_estado, e.expediente_id, e.cliente_id,
                   re.aplica, rd.tipo, rd.tipo_documento_id, td.codigo AS tipo_codigo,
                   (rd.exige_vigencia OR COALESCE(td.exige_vigencia, false)) AS exige_vigencia, rd.codigo, rd.nombre,
                   (SELECT x.adjunto_id FROM portal.adjunto x
                     WHERE x.bufete_id = re.bufete_id AND x.requisito_id = re.requisito_id AND x.estado <> 'RETIRADO')
                       AS activo
              FROM portal.requisito_expediente re
              JOIN portal.expediente_version v ON v.bufete_id = re.bufete_id AND v.version_id = re.version_id
              JOIN portal.expediente e ON e.bufete_id = v.bufete_id AND e.expediente_id = v.expediente_id
                                      AND e.version_actual_id = v.version_id
              JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
              LEFT JOIN catalogo.tipo_documento td ON td.tipo_documento_id = rd.tipo_documento_id
             WHERE re.bufete_id = :bufete AND e.expediente_id = :expediente
            """;

    /** Fragmento comun de la vigencia: adjuntos de versiones BORRADOR / REMITIDA cuyo requisito exige vigencia. */
    private static final String VIGENCIA_FROM = """
              FROM portal.documento d, catalogo.tipo_documento td, portal.requisito_expediente re,
                   catalogo.requisito_def rd, portal.expediente_version v
             WHERE a.bufete_id = :bufete AND (CAST(:documento AS uuid) IS NULL OR a.documento_id = CAST(:documento AS uuid))
               AND d.bufete_id = a.bufete_id AND d.documento_id = a.documento_id
               AND td.tipo_documento_id = d.tipo_documento_id
               AND re.bufete_id = a.bufete_id AND re.requisito_id = a.requisito_id
               AND rd.requisito_def_id = re.requisito_def_id AND (rd.exige_vigencia OR td.exige_vigencia)
               AND v.bufete_id = a.bufete_id AND v.version_id = a.version_id AND v.estado IN ('BORRADOR', 'REMITIDA')
            """;

    private final JdbcClient jdbc;

    public AdjuntoJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<RequisitoCtx> requisito(UUID bufeteId, UUID expedienteId, UUID requisitoId) {
        return jdbc.sql(SELECT_REQUISITO + " AND re.requisito_id = :requisito")
                .param(P_BUFETE, bufeteId)
                .param("expediente", expedienteId)
                .param(P_REQUISITO, requisitoId)
                .query(AdjuntoJdbcRepo::requisitoCtx)
                .optional();
    }

    @Override
    public List<RequisitoCtx> requisitosDocumentales(UUID bufeteId, UUID expedienteId) {
        return jdbc.sql(SELECT_REQUISITO + " AND rd.tipo = 'DOCUMENTO' ORDER BY rd.orden, rd.codigo")
                .param(P_BUFETE, bufeteId)
                .param("expediente", expedienteId)
                .query(AdjuntoJdbcRepo::requisitoCtx)
                .list();
    }

    @Override
    public void insertar(Nuevo n) {
        jdbc.sql("""
                INSERT INTO portal.adjunto (adjunto_id, bufete_id, version_id, requisito_id, documento_id, origen,
                       reemplaza_adjunto_id, creado_por)
                VALUES (:id, :bufete, :version, :requisito, :documento, :origen, CAST(:reemplaza AS uuid), :creadoPor)
            """)
                .param(P_ID, n.id())
                .param(P_BUFETE, n.bufeteId())
                .param(P_VERSION, n.versionId())
                .param(P_REQUISITO, n.requisitoId())
                .param(P_DOCUMENTO, n.documentoId())
                .param("origen", n.origen().name())
                .param("reemplaza", n.reemplazaAdjuntoId())
                .param("creadoPor", n.creadoPor())
                .update();
    }

    @Override
    public Optional<AdjuntoCtx> visible(UUID bufeteId, UUID adjuntoId) {
        return jdbc.sql(SELECT + " WHERE a.bufete_id = :bufete AND a.adjunto_id = :id "
                + " AND portal.fn_nivel_expediente(e.expediente_id) IS NOT NULL")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, adjuntoId)
                .query((rs, n) -> new AdjuntoCtx(vista(rs, n), EstadoVersion.valueOf(rs.getString(COL_VERSION_ESTADO)),
                        rs.getObject(COL_CLIENTE_ID, UUID.class), rs.getObject(COL_DOCUMENTO_ID, UUID.class),
                        rs.getShort("tipo_documento_id"), rs.getBoolean("exige_vigencia")))
                .optional();
    }

    @Override
    public Optional<AdjuntoVista> buscar(UUID bufeteId, UUID adjuntoId) {
        return jdbc.sql(SELECT + " WHERE a.bufete_id = :bufete AND a.adjunto_id = :id")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, adjuntoId)
                .query(AdjuntoJdbcRepo::vista)
                .optional();
    }

    @Override
    public List<AdjuntoVista> deVersion(UUID bufeteId, UUID versionId) {
        return jdbc.sql(SELECT + " WHERE a.bufete_id = :bufete AND a.version_id = :version "
                + " ORDER BY a.creado_en DESC, a.adjunto_id")
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .query(AdjuntoJdbcRepo::vista)
                .list();
    }

    @Override
    public int cambiarEstado(UUID bufeteId, UUID adjuntoId, EstadoAdjunto nuevo, UUID por, String observacion) {
        return jdbc.sql("""
                UPDATE portal.adjunto
                   SET estado = :estado, observacion = COALESCE(CAST(:observacion AS text), observacion),
                       retirado_por = CASE WHEN :estado = 'RETIRADO' THEN CAST(:por AS uuid) ELSE retirado_por END,
                       retirado_en = CASE WHEN :estado = 'RETIRADO' THEN now() ELSE retirado_en END
                 WHERE bufete_id = :bufete AND adjunto_id = :id
            """)
                .param("estado", nuevo.name())
                .param("observacion", observacion)
                .param("por", por)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, adjuntoId)
                .update();
    }

    @Override
    public int retirarPorRechazo(UUID bufeteId, UUID documentoId, UUID por) {
        return jdbc.sql("""
                UPDATE portal.adjunto a
                   SET estado = 'RETIRADO', retirado_por = :por, retirado_en = now(),
                       observacion = 'Archivo rechazado por el análisis de seguridad'
                  FROM portal.expediente_version v
                 WHERE a.bufete_id = :bufete AND a.documento_id = :documento AND a.estado <> 'RETIRADO'
                   AND v.bufete_id = a.bufete_id AND v.version_id = a.version_id AND v.estado = 'BORRADOR'
            """)
                .param("por", por)
                .param(P_BUFETE, bufeteId)
                .param(P_DOCUMENTO, documentoId)
                .update();
    }

    @Override
    public int sincronizarVigencia(UUID bufeteId, UUID documentoId) {
        int vencidos = jdbc.sql("UPDATE portal.adjunto a SET estado = 'VENCIDO' " + VIGENCIA_FROM
                + " AND a.estado IN ('EN_REVISION', 'ACEPTADO') "
                + " AND portal.fn_vence_efectivo(d.vence_en, d.emitido_en, td.vigencia_meses) < portal.fn_hoy()")
                .param(P_BUFETE, bufeteId)
                .param(P_DOCUMENTO, documentoId)
                .update();
        int reactivados = jdbc.sql("UPDATE portal.adjunto a SET estado = 'EN_REVISION' " + VIGENCIA_FROM
                + " AND a.estado = 'VENCIDO' "
                + " AND COALESCE(portal.fn_vence_efectivo(d.vence_en, d.emitido_en, td.vigencia_meses) >= portal.fn_hoy(), true)")
                .param(P_BUFETE, bufeteId)
                .param(P_DOCUMENTO, documentoId)
                .update();
        return vencidos + reactivados;
    }

    @Override
    public List<ItemPaquete> paquete(UUID bufeteId, UUID versionId) {
        return jdbc.sql("""
                SELECT rd.codigo, rd.nombre, a.adjunto_id, a.documento_id, d.nombre_original, d.mime_detectado,
                       d.tamano_bytes, encode(d.sha256, 'hex') AS sha256, a.estado, a.origen,
                       COALESCE(portal.fn_vence_efectivo(d.vence_en, d.emitido_en, td.vigencia_meses) < portal.fn_hoy(), false)
                           AS vencido,
                       portal.fn_vence_efectivo(d.vence_en, d.emitido_en, td.vigencia_meses)::text AS vence
                  FROM portal.adjunto a
                  JOIN portal.documento d ON d.bufete_id = a.bufete_id AND d.documento_id = a.documento_id
                  JOIN catalogo.tipo_documento td ON td.tipo_documento_id = d.tipo_documento_id
                  JOIN portal.requisito_expediente re ON re.bufete_id = a.bufete_id AND re.requisito_id = a.requisito_id
                  JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
                 WHERE a.bufete_id = :bufete AND a.version_id = :version AND a.estado <> 'RETIRADO'
                   AND d.estado_seguridad = 'DISPONIBLE'
                 ORDER BY rd.orden, rd.codigo
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .query((rs, n) -> new ItemPaquete(rs.getString("codigo"), rs.getString("nombre"),
                        rs.getObject("adjunto_id", UUID.class), rs.getObject(COL_DOCUMENTO_ID, UUID.class),
                        rs.getString("nombre_original"), rs.getString("mime_detectado"), rs.getInt("tamano_bytes"),
                        rs.getString("sha256"), rs.getString("estado"), rs.getString("origen"), rs.getBoolean("vencido"),
                        rs.getString("vence")))
                .list();
    }

    private static Short corto(Object valor) {
        return valor == null ? null : ((Number) valor).shortValue();
    }

    private static RequisitoCtx requisitoCtx(ResultSet rs, int n) throws SQLException {
        return new RequisitoCtx(rs.getObject("requisito_id", UUID.class), rs.getObject("version_id", UUID.class),
                rs.getInt("numero"), EstadoVersion.valueOf(rs.getString(COL_VERSION_ESTADO)),
                rs.getObject("expediente_id", UUID.class), rs.getObject(COL_CLIENTE_ID, UUID.class),
                rs.getBoolean("aplica"), rs.getString("tipo"), corto(rs.getObject("tipo_documento_id")),
                rs.getString("tipo_codigo"), rs.getBoolean("exige_vigencia"), rs.getString("codigo"),
                rs.getString("nombre"), rs.getObject("activo", UUID.class));
    }

    private static AdjuntoVista vista(ResultSet rs, int n) throws SQLException {
        return new AdjuntoVista(rs.getObject("adjunto_id", UUID.class), rs.getObject("expediente_id", UUID.class),
                rs.getObject("version_id", UUID.class), rs.getObject("requisito_id", UUID.class),
                rs.getString("req_codigo"), rs.getString("req_nombre"), rs.getObject(COL_DOCUMENTO_ID, UUID.class),
                EstadoAdjunto.valueOf(rs.getString("estado")), (Boolean) rs.getObject("coincide"),
                OrigenAdjunto.valueOf(rs.getString("origen")), rs.getObject("reemplaza_adjunto_id", UUID.class),
                rs.getString("observacion"), EstadoSeguridad.valueOf(rs.getString("estado_seguridad")),
                rs.getBoolean("vencido"), rs.getBoolean("dejo_de_aplicar"), rs.getString("nombre_original"),
                rs.getString("mime_detectado"), rs.getInt("tamano_bytes"), rs.getString("sha256"),
                rs.getObject("emitido_en", LocalDate.class), rs.getObject("vence_en", LocalDate.class),
                rs.getInt("version_doc"), new Persona(rs.getObject("creado_por", UUID.class), rs.getString("creado_nombre")),
                rs.getObject("creado_en", OffsetDateTime.class), rs.getObject("retirado_en", OffsetDateTime.class));
    }

    @Override
    public boolean archivoEnOtroRequisito(UUID bufeteId, UUID versionId, UUID requisitoId, String sha256Hex,
                                          UUID documentoId) {
        return Boolean.TRUE.equals(jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM portal.adjunto a
                      JOIN portal.documento d ON d.bufete_id = a.bufete_id AND d.documento_id = a.documento_id
                     WHERE a.bufete_id = :bufete AND a.version_id = :version AND a.requisito_id <> :requisito
                       AND a.estado <> 'RETIRADO'
                       AND (d.sha256 = decode(:sha, 'hex')
                            OR d.sha256 = (SELECT o.sha256 FROM portal.documento o
                                            WHERE o.bufete_id = :bufete AND o.documento_id = :documento)))
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .param(P_REQUISITO, requisitoId)
                .param("sha", sha256Hex)
                .param(P_DOCUMENTO, documentoId)
                .query(Boolean.class)
                .single());
    }

}
