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
import pa.tramites.portal.documentos.app.DocumentoRepositorio;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.CuarentenaItem;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.DocumentoVista;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.TipoDoc;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.UsoDocumento;
import pa.tramites.portal.documentos.dominio.EstadoAdjunto;
import pa.tramites.portal.documentos.dominio.EstadoSeguridad;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Persona;

/**
 * SQL parametrizado de documentos. La visibilidad se evalua en SQL con {@code fn_nivel_documento} (relacion de acceso)
 * y el contenido (BYTEA) nunca se lee aqui: vive en {@code documento_blob} tras {@code AlmacenDocumental}.
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class DocumentoJdbcRepo implements DocumentoRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_ID = "id";
    private static final String P_LIMITE = "limite";
    private static final String P_DESPLAZAMIENTO = "desplazamiento";
    private static final String COL_SUBIDO_POR = "subido_por";
    private static final String COL_SUBIDO_EN = "subido_en";
    private static final String COL_TIPO_CODIGO = "tipo_codigo";

    private static final String COLUMNAS = """
            SELECT d.documento_id, d.cliente_id, c.nombres || ' ' || c.apellidos AS cliente_nombre, td.codigo AS tipo_codigo,
                   td.nombre AS tipo_nombre, td.exige_vigencia, d.nombre_original, d.mime_detectado, d.tamano_bytes,
                   encode(d.sha256, 'hex') AS sha256, d.estado_seguridad, d.motivo_rechazo, d.emitido_en, d.vence_en,
                   portal.fn_vence_efectivo(d.vence_en, d.emitido_en, td.vigencia_meses) AS vence_efectivo,
                   COALESCE(portal.fn_vence_efectivo(d.vence_en, d.emitido_en, td.vigencia_meses) < portal.fn_hoy(), false)
                       AS vencido,
                   d.version_doc, d.reemplaza_documento_id, d.subido_por, m.nombre_completo AS subido_nombre, d.subido_en,
                   (SELECT count(*) FROM portal.adjunto a WHERE a.bufete_id = d.bufete_id
                       AND a.documento_id = d.documento_id AND a.estado <> 'RETIRADO') AS usos,
                   nv.nivel
            """;

    private static final String FROM_DOC = """
              FROM portal.documento d
              JOIN catalogo.tipo_documento td ON td.tipo_documento_id = d.tipo_documento_id
              JOIN portal.miembro m ON m.bufete_id = d.bufete_id AND m.usuario_id = d.subido_por
              JOIN portal.cliente c ON c.bufete_id = d.bufete_id AND c.cliente_id = d.cliente_id
             CROSS JOIN LATERAL (SELECT portal.fn_nivel_documento(d.documento_id) AS nivel) nv
            """;

    private static final String SELECT = COLUMNAS + FROM_DOC;

    private static final String FILTROS = """
             WHERE d.bufete_id = :bufete AND nv.nivel IS NOT NULL
               AND (CAST(:cliente AS uuid) IS NULL OR d.cliente_id = CAST(:cliente AS uuid))
               AND (CAST(:tipo AS text) IS NULL OR td.codigo = CAST(:tipo AS text))
               AND (CAST(:estado AS text) IS NULL OR d.estado_seguridad = CAST(:estado AS text))
               AND NOT EXISTS (SELECT 1 FROM unnest(CAST(:tokens AS text[])) tk
                                WHERE d.nombre_original NOT ILIKE '%' || tk || '%')
            """;

    private final JdbcClient jdbc;

    public DocumentoJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insertar(Nuevo n) {
        jdbc.sql("""
                INSERT INTO portal.documento (documento_id, bufete_id, cliente_id, tipo_documento_id, nombre_original,
                       mime_detectado, tamano_bytes, sha256, emitido_en, vence_en, version_doc, reemplaza_documento_id,
                       subido_por)
                VALUES (:id, :bufete, :cliente, :tipo, :nombre, :mime, :tamano, decode(:sha, 'hex'),
                        CAST(:emitido AS date), CAST(:vence AS date), :version, CAST(:reemplaza AS uuid), :subidoPor)
            """)
                .param(P_ID, n.id())
                .param(P_BUFETE, n.bufeteId())
                .param("cliente", n.clienteId())
                .param("tipo", n.tipoDocumentoId())
                .param("nombre", n.nombreOriginal())
                .param("mime", n.mime())
                .param("tamano", n.tamanoBytes())
                .param("sha", n.sha256Hex())
                .param("emitido", n.emitidoEn())
                .param("vence", n.venceEn())
                .param("version", n.versionDoc())
                .param("reemplaza", n.reemplazaDocumentoId())
                .param("subidoPor", n.subidoPor())
                .update();
    }

    @Override
    public Optional<DocumentoVista> visible(UUID bufeteId, UUID id) {
        return jdbc.sql(SELECT + " WHERE d.bufete_id = :bufete AND d.documento_id = :id AND nv.nivel IS NOT NULL")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query(DocumentoJdbcRepo::vista)
                .optional();
    }

    @Override
    public Optional<DocumentoVista> buscar(UUID bufeteId, UUID id) {
        return jdbc.sql(SELECT + " WHERE d.bufete_id = :bufete AND d.documento_id = :id")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query(DocumentoJdbcRepo::vista)
                .optional();
    }

    @Override
    public Optional<UUID> duplicadoEnCliente(UUID bufeteId, UUID clienteId, String sha256Hex, UUID excepto) {
        return jdbc.sql("""
                SELECT d.documento_id FROM portal.documento d
                 WHERE d.bufete_id = :bufete AND d.cliente_id = :cliente AND d.sha256 = decode(:sha, 'hex')
                   AND d.documento_id <> :excepto AND d.estado_seguridad <> 'RECHAZADO'
                   AND portal.fn_acceso_documento(d.documento_id)
                 ORDER BY d.subido_en DESC LIMIT 1
            """)
                .param(P_BUFETE, bufeteId)
                .param("cliente", clienteId)
                .param("sha", sha256Hex)
                .param("excepto", excepto)
                .query(UUID.class)
                .optional();
    }

    @Override
    public int resolver(UUID bufeteId, UUID id, EstadoSeguridad nuevo, String motivo, String analizador) {
        return jdbc.sql("""
                UPDATE portal.documento
                   SET estado_seguridad = :estado,
                       motivo_rechazo = CASE WHEN :estado = 'RECHAZADO' THEN CAST(:motivo AS text) ELSE NULL END,
                       analizador = :analizador, analizado_en = now()
                 WHERE bufete_id = :bufete AND documento_id = :id AND estado_seguridad = 'CUARENTENA'
            """)
                .param("estado", nuevo.name())
                .param("motivo", motivo)
                .param("analizador", analizador)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .update();
    }

    @Override
    public int anotarAnalisis(UUID bufeteId, UUID id, String analizador) {
        return jdbc.sql("""
                UPDATE portal.documento SET analizador = :analizador, analizado_en = now()
                 WHERE bufete_id = :bufete AND documento_id = :id AND estado_seguridad = 'CUARENTENA'
            """)
                .param("analizador", analizador)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .update();
    }

    @Override
    public int catalogar(UUID bufeteId, UUID id, Short tipoDocumentoId, LocalDate emitidoEn, LocalDate venceEn) {
        return jdbc.sql("""
                UPDATE portal.documento
                   SET tipo_documento_id = COALESCE(CAST(:tipo AS smallint), tipo_documento_id),
                       emitido_en = CAST(:emitido AS date), vence_en = CAST(:vence AS date)
                 WHERE bufete_id = :bufete AND documento_id = :id
            """)
                .param("tipo", tipoDocumentoId)
                .param("emitido", emitidoEn)
                .param("vence", venceEn)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .update();
    }

    @Override
    public List<DocumentoVista> listar(UUID bufeteId, Filtro f, int pagina, int tamano) {
        return enlazar(jdbc.sql(SELECT + FILTROS + " ORDER BY d.subido_en DESC, d.documento_id "
                + " LIMIT :limite OFFSET :desplazamiento"), bufeteId, f)
                .param(P_LIMITE, tamano)
                .param(P_DESPLAZAMIENTO, (long) pagina * tamano)
                .query(DocumentoJdbcRepo::vista)
                .list();
    }

    @Override
    public long contar(UUID bufeteId, Filtro f) {
        return enlazar(jdbc.sql("SELECT count(*) " + FROM_DOC + FILTROS),
                bufeteId, f).query(Long.class).single();
    }

    private static JdbcClient.StatementSpec enlazar(JdbcClient.StatementSpec spec, UUID bufeteId, Filtro f) {
        return spec.param(P_BUFETE, bufeteId)
                .param("cliente", f.clienteId())
                .param("tipo", f.tipoCodigo())
                .param("estado", f.estado() == null ? null : f.estado().name())
                .param("tokens", f.tokens().toArray(String[]::new));
    }

    @Override
    public List<DocumentoVista> cadena(UUID bufeteId, UUID id) {
        return jdbc.sql("""
                WITH RECURSIVE arriba AS (
                    SELECT documento_id, reemplaza_documento_id FROM portal.documento
                     WHERE bufete_id = :bufete AND documento_id = :id
                    UNION ALL
                    SELECT d.documento_id, d.reemplaza_documento_id FROM portal.documento d
                      JOIN arriba a ON d.documento_id = a.reemplaza_documento_id WHERE d.bufete_id = :bufete),
                raiz AS (SELECT documento_id FROM arriba WHERE reemplaza_documento_id IS NULL),
                abajo AS (
                    SELECT documento_id FROM raiz
                    UNION ALL
                    SELECT d.documento_id FROM portal.documento d
                      JOIN abajo b ON d.reemplaza_documento_id = b.documento_id WHERE d.bufete_id = :bufete)
                """ + SELECT + """

                 WHERE d.bufete_id = :bufete AND nv.nivel IS NOT NULL AND d.documento_id IN (SELECT documento_id FROM abajo)
                 ORDER BY d.version_doc, d.subido_en
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query(DocumentoJdbcRepo::vista)
                .list();
    }

    @Override
    public List<UsoDocumento> usos(UUID bufeteId, UUID documentoId) {
        return jdbc.sql("""
                SELECT a.adjunto_id, e.expediente_id, e.codigo, v.numero, v.estado AS version_estado, v.remitida_en,
                       a.estado AS adjunto_estado, rd.codigo AS requisito_codigo
                  FROM portal.adjunto a
                  JOIN portal.expediente_version v ON v.bufete_id = a.bufete_id AND v.version_id = a.version_id
                  JOIN portal.expediente e ON e.bufete_id = v.bufete_id AND e.expediente_id = v.expediente_id
                  JOIN portal.requisito_expediente re ON re.bufete_id = a.bufete_id AND re.requisito_id = a.requisito_id
                  JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
                 WHERE a.bufete_id = :bufete AND a.documento_id = :id
                   AND portal.fn_nivel_expediente(e.expediente_id) IS NOT NULL
                 ORDER BY v.numero, a.creado_en
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, documentoId)
                .query((rs, n) -> new UsoDocumento(rs.getObject("adjunto_id", UUID.class),
                        rs.getObject("expediente_id", UUID.class), rs.getString("codigo"), rs.getInt("numero"),
                        EstadoVersion.valueOf(rs.getString("version_estado")),
                        rs.getObject("remitida_en", OffsetDateTime.class),
                        EstadoAdjunto.valueOf(rs.getString("adjunto_estado")), rs.getString("requisito_codigo")))
                .list();
    }

    private static final String SELECT_CUARENTENA = """
            SELECT d.documento_id, d.estado_seguridad, d.motivo_rechazo, td.codigo AS tipo_codigo, d.tamano_bytes,
                   left(encode(d.sha256, 'hex'), 12) AS huella, d.analizador, d.analizado_en, d.subido_por,
                   m.nombre_completo AS subido_nombre, d.subido_en
              FROM portal.documento d
              JOIN catalogo.tipo_documento td ON td.tipo_documento_id = d.tipo_documento_id
              JOIN portal.miembro m ON m.bufete_id = d.bufete_id AND m.usuario_id = d.subido_por
             WHERE d.bufete_id = :bufete
            """;

    @Override
    public List<CuarentenaItem> cuarentena(UUID bufeteId, int pagina, int tamano) {
        return jdbc.sql(SELECT_CUARENTENA + " AND d.estado_seguridad <> 'DISPONIBLE' ORDER BY d.subido_en DESC, d.documento_id LIMIT :limite OFFSET :desplazamiento")
                .param(P_BUFETE, bufeteId)
                .param(P_LIMITE, tamano)
                .param(P_DESPLAZAMIENTO, (long) pagina * tamano)
                .query(DocumentoJdbcRepo::itemCuarentena)
                .list();
    }

    @Override
    public long contarCuarentena(UUID bufeteId) {
        return jdbc.sql("SELECT count(*) FROM portal.documento WHERE bufete_id = :bufete AND estado_seguridad <> 'DISPONIBLE'")
                .param(P_BUFETE, bufeteId)
                .query(Long.class)
                .single();
    }

    @Override
    public Optional<CuarentenaItem> itemCuarentena(UUID bufeteId, UUID id) {
        return jdbc.sql(SELECT_CUARENTENA + " AND d.documento_id = :id")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query(DocumentoJdbcRepo::itemCuarentena)
                .optional();
    }

    @Override
    public Optional<Short> tipoDocumentoId(String codigo) {
        return jdbc.sql("SELECT tipo_documento_id FROM catalogo.tipo_documento WHERE codigo = :codigo")
                .param("codigo", codigo)
                .query(Short.class)
                .optional();
    }

    @Override
    public Optional<TipoDoc> tipoDeDocumento(short tipoDocumentoId) {
        return jdbc.sql("SELECT codigo, nombre, exige_vigencia FROM catalogo.tipo_documento WHERE tipo_documento_id = :id")
                .param(P_ID, tipoDocumentoId)
                .query((rs, n) -> new TipoDoc(rs.getString("codigo"), rs.getString("nombre"), rs.getBoolean("exige_vigencia")))
                .optional();
    }

    private static CuarentenaItem itemCuarentena(ResultSet rs, int n) throws SQLException {
        return new CuarentenaItem(rs.getObject("documento_id", UUID.class),
                EstadoSeguridad.valueOf(rs.getString("estado_seguridad")), rs.getString("motivo_rechazo"),
                rs.getString(COL_TIPO_CODIGO), rs.getInt("tamano_bytes"), rs.getString("huella"),
                rs.getString("analizador"), rs.getObject("analizado_en", OffsetDateTime.class),
                new Persona(rs.getObject(COL_SUBIDO_POR, UUID.class), rs.getString("subido_nombre")),
                rs.getObject(COL_SUBIDO_EN, OffsetDateTime.class));
    }

    private static DocumentoVista vista(ResultSet rs, int n) throws SQLException {
        EstadoSeguridad estado = EstadoSeguridad.valueOf(rs.getString("estado_seguridad"));
        return new DocumentoVista(rs.getObject("documento_id", UUID.class), rs.getObject("cliente_id", UUID.class),
                rs.getString("cliente_nombre"),
                new TipoDoc(rs.getString(COL_TIPO_CODIGO), rs.getString("tipo_nombre"), rs.getBoolean("exige_vigencia")),
                rs.getString("nombre_original"), rs.getString("mime_detectado"), rs.getInt("tamano_bytes"),
                rs.getString("sha256"), estado, rs.getString("motivo_rechazo"), rs.getObject("emitido_en", LocalDate.class),
                rs.getObject("vence_en", LocalDate.class), rs.getObject("vence_efectivo", LocalDate.class),
                rs.getBoolean("vencido"), rs.getInt("version_doc"), rs.getObject("reemplaza_documento_id", UUID.class),
                new Persona(rs.getObject(COL_SUBIDO_POR, UUID.class), rs.getString("subido_nombre")),
                rs.getObject(COL_SUBIDO_EN, OffsetDateTime.class), rs.getInt("usos"), rs.getString("nivel"),
                estado == EstadoSeguridad.DISPONIBLE);
    }
}
