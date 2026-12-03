package pa.tramites.portal.catalogo.infra;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.catalogo.app.CatalogoRepositorio;
import pa.tramites.portal.catalogo.dominio.AccionCatalogo;
import pa.tramites.portal.catalogo.dominio.AlcanceModalidad;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Campo;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Cambio;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Modalidad;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Nacionalidad;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Requisito;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Seccion;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.TipoDocumento;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Version;
import pa.tramites.portal.catalogo.dominio.Edicion;
import pa.tramites.portal.catalogo.dominio.EstadoFormulario;
import pa.tramites.portal.catalogo.dominio.ReglaFecha;
import pa.tramites.portal.catalogo.dominio.TipoCampo;
import pa.tramites.portal.catalogo.dominio.TipoRequisito;
import pa.tramites.portal.catalogo.dominio.TipoVerificacion;

/** SQL parametrizado del catalogo. Las columnas jsonb se escriben con CAST(:x AS jsonb) y se leen como texto. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class CatalogoJdbcRepo implements CatalogoRepositorio {

    private static final String C_ORDEN = "orden";
    private static final String C_NOMBRE = "nombre";
    private static final String P_A_VALIDAR = "aValidar";
    private static final String COL_FECHA_REVISION = "fecha_revision";

    private static final String P_VERSION = "version";
    private static final String P_MODALIDAD = "modalidad";
    private static final String P_FUENTE = "fuente";
    private static final String P_FECHA = "fecha";
    private static final String P_APROBADOR = "aprobador";
    private static final String P_CODIGO = "codigo";
    private static final String P_APLICA_SI = "aplicaSi";
    private static final String COL_VERSION_ID = "formulario_version_id";
    private static final String COL_A_VALIDAR = "a_validar";

    private static final String SELECT_MODALIDAD = """
            SELECT m.modalidad_id, m.codigo, m.nombre, m.descripcion, m.alcance, m.es_residencia, m.orden, m.activa,
                   pv.formulario_version_id AS version_id, pv.numero AS version_numero,
                   COALESCE(pv.a_validar, true) AS a_validar
              FROM catalogo.modalidad m
              LEFT JOIN catalogo.formulario_version pv ON pv.modalidad_id = m.modalidad_id AND pv.estado = 'PUBLICADA'
            """;

    private static final String SELECT_VERSION = """
            SELECT v.formulario_version_id, v.modalidad_id, v.numero, v.estado, v.fuente, v.fuente_url, v.fecha_revision,
                   v.aprobador, v.a_validar, v.publicada_en, v.notas
              FROM catalogo.formulario_version v
            """;

    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public CatalogoJdbcRepo(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public List<Modalidad> modalidades() {
        return jdbc.sql(SELECT_MODALIDAD + " ORDER BY m.orden").query(CatalogoJdbcRepo::mapearModalidad).list();
    }

    @Override
    public Optional<Modalidad> modalidad(short id) {
        return jdbc.sql(SELECT_MODALIDAD + " WHERE m.modalidad_id = :id").param("id", id)
                .query(CatalogoJdbcRepo::mapearModalidad).optional();
    }

    @Override
    public List<Version> versiones(short modalidadId) {
        return jdbc.sql(SELECT_VERSION + " WHERE v.modalidad_id = :modalidad ORDER BY v.numero DESC")
                .param(P_MODALIDAD, modalidadId).query(CatalogoJdbcRepo::mapearVersion).list();
    }

    @Override
    public Optional<Version> version(UUID versionId) {
        return jdbc.sql(SELECT_VERSION + " WHERE v.formulario_version_id = :id").param("id", versionId)
                .query(CatalogoJdbcRepo::mapearVersion).optional();
    }

    @Override
    public Optional<Version> versionVigente(short modalidadId) {
        return jdbc.sql(SELECT_VERSION + """

                 WHERE v.modalidad_id = :modalidad
                 ORDER BY (v.estado = 'PUBLICADA') DESC, v.numero DESC
                 LIMIT 1
            """).param(P_MODALIDAD, modalidadId).query(CatalogoJdbcRepo::mapearVersion).optional();
    }

    @Override
    public List<Requisito> requisitos(UUID versionId) {
        return jdbc.sql("""
                SELECT r.requisito_def_id, r.codigo, r.nombre, r.tipo, r.obligatorio, r.aplica_si::text AS aplica_si,
                       r.campo_clave, td.codigo AS tipo_documento, td.nombre AS tipo_documento_nombre, r.exige_vigencia,
                       r.entidad_codigo, r.verificacion_tipo, r.parametros_campos, r.a_validar, r.orden,
                       v.fuente, v.fecha_revision
                  FROM catalogo.requisito_def r
                  JOIN catalogo.formulario_version v ON v.formulario_version_id = r.formulario_version_id
                  LEFT JOIN catalogo.tipo_documento td ON td.tipo_documento_id = r.tipo_documento_id
                 WHERE r.formulario_version_id = :version
                 ORDER BY r.orden, r.codigo
            """)
                .param(P_VERSION, versionId)
                .query(this::mapearRequisito)
                .list();
    }

    @Override
    public List<Seccion> secciones(UUID versionId) {
        List<Campo> campos = new ArrayList<>();
        Map<UUID, UUID> campoSeccion = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT c.campo_id, c.seccion_id, c.clave, c.etiqueta, c.ayuda, c.tipo, c.requerido,
                       c.requerido_si::text AS requerido_si, c.visible_si::text AS visible_si, c.opciones::text AS opciones,
                       c.unidad, c.min_num, c.max_num, c.regla_fecha, c.regla_fecha_ref, c.moneda_campo, c.orden,
                       c.a_validar
                  FROM catalogo.formulario_campo c
                 WHERE c.formulario_version_id = :version
                 ORDER BY c.orden, c.clave
            """)
                .param(P_VERSION, versionId)
                .query((rs, n) -> {
                    Campo campo = mapearCampo(rs);
                    campos.add(campo);
                    campoSeccion.put(campo.id(), rs.getObject("seccion_id", UUID.class));
                    return campo;
                }).list();
        return jdbc.sql("""
                SELECT s.seccion_id, s.codigo, s.titulo, s.orden FROM catalogo.formulario_seccion s
                 WHERE s.formulario_version_id = :version ORDER BY s.orden, s.codigo
            """)
                .param(P_VERSION, versionId)
                .query((rs, n) -> {
                    UUID id = rs.getObject("seccion_id", UUID.class);
                    List<Campo> propios = campos.stream().filter(c -> id.equals(campoSeccion.get(c.id()))).toList();
                    return new Seccion(id, rs.getString(P_CODIGO), rs.getString("titulo"), rs.getInt(C_ORDEN), propios);
                }).list();
    }

    @Override
    public List<Nacionalidad> nacionalidades() {
        return jdbc.sql("SELECT nacionalidad_id, iso3, nombre FROM catalogo.nacionalidad ORDER BY nombre")
                .query((rs, n) -> new Nacionalidad(rs.getShort("nacionalidad_id"), rs.getString("iso3").trim(),
                        rs.getString(C_NOMBRE)))
                .list();
    }

    @Override
    public List<TipoDocumento> tiposDocumento() {
        return jdbc.sql("""
                SELECT tipo_documento_id, codigo, nombre, exige_vigencia, vigencia_meses, a_validar
                  FROM catalogo.tipo_documento ORDER BY tipo_documento_id
            """)
                .query((rs, n) -> new TipoDocumento(rs.getShort("tipo_documento_id"), rs.getString(P_CODIGO),
                        rs.getString(C_NOMBRE), rs.getBoolean("exige_vigencia"),
                        vigencia(rs.getObject("vigencia_meses")), rs.getBoolean(COL_A_VALIDAR)))
                .list();
    }

    @Override
    public Set<String> codigosTipoDocumento() {
        return new HashSet<>(jdbc.sql("SELECT codigo FROM catalogo.tipo_documento").query(String.class).list());
    }

    @Override
    public UUID crearVersion(short modalidadId, UUID proveedorId) {
        return jdbc.sql("""
                INSERT INTO catalogo.formulario_version (modalidad_id, numero, estado, creado_por)
                SELECT :modalidad, COALESCE(max(numero), 0) + 1, 'BORRADOR_A_VALIDAR', :proveedor
                  FROM catalogo.formulario_version WHERE modalidad_id = :modalidad
                RETURNING formulario_version_id
            """)
                .param(P_MODALIDAD, modalidadId)
                .param("proveedor", proveedorId)
                .query(UUID.class)
                .single();
    }

    @Override
    public int actualizarMetadatos(UUID versionId, Edicion e) {
        return jdbc.sql("""
                UPDATE catalogo.formulario_version
                   SET fuente = COALESCE(:fuente, fuente), fuente_url = COALESCE(:fuenteUrl, fuente_url),
                       fecha_revision = COALESCE(CAST(:fecha AS date), fecha_revision),
                       aprobador = COALESCE(:aprobador, aprobador), notas = COALESCE(:notas, notas),
                       a_validar = COALESCE(CAST(:aValidar AS boolean), a_validar)
                 WHERE formulario_version_id = :id AND estado = 'BORRADOR_A_VALIDAR'
            """)
                .param(P_FUENTE, e.fuente())
                .param("fuenteUrl", e.fuenteUrl())
                .param(P_FECHA, e.fechaRevision())
                .param(P_APROBADOR, e.aprobador())
                .param("notas", e.notas())
                .param(P_A_VALIDAR, e.aValidar())
                .param("id", versionId)
                .update();
    }

    @Override
    public void borrarContenido(UUID versionId) {
        jdbc.sql("DELETE FROM catalogo.requisito_def WHERE formulario_version_id = :v").param("v", versionId).update();
        jdbc.sql("DELETE FROM catalogo.formulario_campo WHERE formulario_version_id = :v").param("v", versionId).update();
        jdbc.sql("DELETE FROM catalogo.formulario_seccion WHERE formulario_version_id = :v").param("v", versionId).update();
    }

    @Override
    public void insertarSeccion(UUID versionId, Edicion.SeccionIn s) {
        jdbc.sql("""
                INSERT INTO catalogo.formulario_seccion (formulario_version_id, codigo, titulo, orden)
                VALUES (:version, :codigo, :titulo, :orden)
            """)
                .param(P_VERSION, versionId)
                .param(P_CODIGO, s.codigo())
                .param("titulo", s.titulo())
                .param(C_ORDEN, s.orden())
                .update();
    }

    @Override
    public void insertarCampo(UUID versionId, Edicion.CampoIn c) {
        jdbc.sql("""
                INSERT INTO catalogo.formulario_campo (formulario_version_id, seccion_id, clave, etiqueta, ayuda, tipo,
                       requerido, requerido_si, visible_si, opciones, unidad, min_num, max_num, regla_fecha,
                       regla_fecha_ref, moneda_campo, orden, a_validar)
                VALUES (:version,
                        (SELECT s.seccion_id FROM catalogo.formulario_seccion s
                          WHERE s.formulario_version_id = :version AND s.codigo = :seccion),
                        :clave, :etiqueta, :ayuda, :tipo, :requerido, CAST(:requeridoSi AS jsonb),
                        CAST(:visibleSi AS jsonb), CAST(:opciones AS jsonb), :unidad, :min, :max, :regla, :reglaRef,
                        :moneda, :orden, COALESCE(CAST(:aValidar AS boolean), true))
            """)
                .param(P_VERSION, versionId)
                .param("seccion", c.seccion())
                .param("clave", c.clave())
                .param("etiqueta", c.etiqueta())
                .param("ayuda", c.ayuda())
                .param("tipo", c.tipo().name())
                .param("requerido", c.requerido())
                .param("requeridoSi", json(c.requeridoSi()))
                .param("visibleSi", json(c.visibleSi()))
                .param("opciones", json(c.opciones()))
                .param("unidad", c.unidad())
                .param("min", c.minNum())
                .param("max", c.maxNum())
                .param("regla", c.reglaFecha() == null ? null : c.reglaFecha().name())
                .param("reglaRef", c.reglaFechaRef())
                .param("moneda", c.monedaCampo())
                .param(C_ORDEN, c.orden())
                .param(P_A_VALIDAR, c.aValidar())
                .update();
    }

    @Override
    public void insertarRequisito(UUID versionId, Edicion.RequisitoIn r) {
        jdbc.sql("""
                INSERT INTO catalogo.requisito_def (formulario_version_id, codigo, nombre, tipo, obligatorio, aplica_si,
                       campo_clave, tipo_documento_id, exige_vigencia, entidad_codigo, verificacion_tipo,
                       parametros_campos, a_validar, orden)
                VALUES (:version, :codigo, :nombre, :tipo, :obligatorio, CAST(:aplicaSi AS jsonb), :campoClave,
                        (SELECT t.tipo_documento_id FROM catalogo.tipo_documento t WHERE t.codigo = :tipoDocumento),
                        :vigencia, :entidad, :vtipo, CAST(:parametros AS text[]), COALESCE(CAST(:aValidar AS boolean), true),
                        :orden)
            """)
                .param(P_VERSION, versionId)
                .param(P_CODIGO, r.codigo())
                .param(C_NOMBRE, r.nombre())
                .param("tipo", r.tipo().name())
                .param("obligatorio", r.obligatorio())
                .param(P_APLICA_SI, json(r.aplicaSi()))
                .param("campoClave", r.campoClave())
                .param("tipoDocumento", r.tipoDocumento())
                .param("vigencia", r.exigeVigencia())
                .param("entidad", r.entidad() == null ? null : r.entidad().name())
                .param("vtipo", r.verificacionTipo() == null ? null : r.verificacionTipo().name())
                .param("parametros", r.parametrosCampos() == null ? null : r.parametrosCampos().toArray(String[]::new))
                .param(P_A_VALIDAR, r.aValidar())
                .param(C_ORDEN, r.orden())
                .update();
    }

    @Override
    public long[] contarContenido(UUID versionId) {
        return jdbc.sql("""
                SELECT (SELECT count(*) FROM catalogo.formulario_seccion WHERE formulario_version_id = :v),
                       (SELECT count(*) FROM catalogo.formulario_campo WHERE formulario_version_id = :v),
                       (SELECT count(*) FROM catalogo.requisito_def WHERE formulario_version_id = :v)
            """)
                .param("v", versionId)
                .query((rs, n) -> new long[] {rs.getLong(1), rs.getLong(2), rs.getLong(3)})
                .single();
    }

    @Override
    public int retirarPublicadaDe(short modalidadId) {
        return jdbc.sql("UPDATE catalogo.formulario_version SET estado = 'RETIRADA' WHERE modalidad_id = :modalidad AND estado = 'PUBLICADA'")
                .param(P_MODALIDAD, modalidadId)
                .update();
    }

    @Override
    public int publicar(UUID versionId, String fuente, String fuenteUrl, LocalDate fechaRevision, String aprobador,
                        boolean aValidar) {
        return jdbc.sql("""
                UPDATE catalogo.formulario_version
                   SET estado = 'PUBLICADA', publicada_en = now(), fuente = :fuente, fuente_url = :fuenteUrl,
                       fecha_revision = :fecha, aprobador = :aprobador, a_validar = :aValidar
                 WHERE formulario_version_id = :id AND estado = 'BORRADOR_A_VALIDAR'
            """)
                .param(P_FUENTE, fuente)
                .param("fuenteUrl", fuenteUrl)
                .param(P_FECHA, fechaRevision)
                .param(P_APROBADOR, aprobador)
                .param(P_A_VALIDAR, aValidar)
                .param("id", versionId)
                .update();
    }

    @Override
    public int retirar(UUID versionId) {
        return jdbc.sql("UPDATE catalogo.formulario_version SET estado = 'RETIRADA' WHERE formulario_version_id = :id AND estado = 'PUBLICADA'")
                .param("id", versionId)
                .update();
    }

    @Override
    public void registrarCambio(UUID versionId, UUID proveedorId, AccionCatalogo accion, String detalleJson, String fuente,
                                LocalDate fechaRevision, String aprobador) {
        jdbc.sql("""
                INSERT INTO catalogo.catalogo_cambio (formulario_version_id, proveedor_id, accion, detalle, fuente,
                                                      fecha_revision, aprobador)
                VALUES (:version, :proveedor, :accion, CAST(:detalle AS jsonb), :fuente, :fecha, :aprobador)
            """)
                .param(P_VERSION, versionId)
                .param("proveedor", proveedorId)
                .param("accion", accion.name())
                .param("detalle", detalleJson)
                .param(P_FUENTE, fuente)
                .param(P_FECHA, fechaRevision)
                .param(P_APROBADOR, aprobador)
                .update();
    }

    @Override
    public List<Cambio> cambios(UUID versionId) {
        return jdbc.sql("""
                SELECT cambio_id, formulario_version_id, proveedor_id, accion, detalle::text AS detalle, fuente,
                       fecha_revision, aprobador, creado_en
                  FROM catalogo.catalogo_cambio WHERE formulario_version_id = :version
                 ORDER BY creado_en DESC, cambio_id
            """)
                .param(P_VERSION, versionId)
                .query((rs, n) -> new Cambio(rs.getObject("cambio_id", UUID.class),
                        rs.getObject(COL_VERSION_ID, UUID.class), rs.getObject("proveedor_id", UUID.class),
                        AccionCatalogo.valueOf(rs.getString("accion")), leer(rs.getString("detalle")),
                        rs.getString(P_FUENTE), rs.getObject(COL_FECHA_REVISION, LocalDate.class),
                        rs.getString(P_APROBADOR), rs.getObject("creado_en", OffsetDateTime.class)))
                .list();
    }

    // ===== mapeo =====

    private static Short vigencia(Object valor) {
        return valor == null ? null : ((Number) valor).shortValue();
    }

    private JsonNode leer(String json) {
        if (json == null) {
            return null;
        }
        try {
            return mapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON del catalogo no valido", e);
        }
    }

    private String json(JsonNode nodo) {
        if (nodo == null || nodo.isNull()) {
            return null;
        }
        try {
            return mapper.writeValueAsString(nodo);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("JSON no serializable", e);
        }
    }

    private static Modalidad mapearModalidad(ResultSet rs, int fila) throws SQLException {
        AlcanceModalidad alcance = AlcanceModalidad.valueOf(rs.getString("alcance"));
        boolean activa = rs.getBoolean("activa");
        UUID versionId = rs.getObject("version_id", UUID.class);
        boolean aValidar = rs.getBoolean(COL_A_VALIDAR);
        List<String> insignias = new ArrayList<>();
        if (aValidar) {
            insignias.add("A_VALIDAR");
        }
        if (alcance == AlcanceModalidad.AMPLIACION) {
            insignias.add("AMPLIACION");
        }
        boolean creable = activa && alcance == AlcanceModalidad.NUCLEO && versionId != null;
        return new Modalidad(rs.getShort("modalidad_id"), rs.getString(P_CODIGO), rs.getString(C_NOMBRE),
                rs.getString("descripcion"), alcance, rs.getBoolean("es_residencia"), rs.getInt(C_ORDEN), activa, creable,
                aValidar, insignias, versionId, (Integer) rs.getObject("version_numero"));
    }

    private static Version mapearVersion(ResultSet rs, int fila) throws SQLException {
        return new Version(rs.getObject(COL_VERSION_ID, UUID.class), rs.getShort("modalidad_id"), rs.getInt("numero"),
                EstadoFormulario.valueOf(rs.getString("estado")), rs.getString(P_FUENTE), rs.getString("fuente_url"),
                rs.getObject(COL_FECHA_REVISION, LocalDate.class), rs.getString(P_APROBADOR), rs.getBoolean(COL_A_VALIDAR),
                rs.getObject("publicada_en", OffsetDateTime.class), rs.getString("notas"));
    }

    private Requisito mapearRequisito(ResultSet rs, int fila) throws SQLException {
        java.sql.Array parametros = rs.getArray("parametros_campos");
        List<String> lista = parametros == null ? null : Arrays.asList((String[]) parametros.getArray());
        String verificacion = rs.getString("verificacion_tipo");
        return new Requisito(rs.getObject("requisito_def_id", UUID.class), rs.getString(P_CODIGO), rs.getString(C_NOMBRE),
                TipoRequisito.valueOf(rs.getString("tipo")), rs.getBoolean("obligatorio"), leer(rs.getString("aplica_si")),
                rs.getString("campo_clave"), rs.getString("tipo_documento"), rs.getString("tipo_documento_nombre"),
                rs.getBoolean("exige_vigencia"), rs.getString("entidad_codigo"),
                verificacion == null ? null : TipoVerificacion.valueOf(verificacion), lista,
                rs.getBoolean(COL_A_VALIDAR), rs.getInt(C_ORDEN), rs.getString(P_FUENTE),
                rs.getObject(COL_FECHA_REVISION, LocalDate.class));
    }

    private Campo mapearCampo(ResultSet rs) throws SQLException {
        String regla = rs.getString("regla_fecha");
        BigDecimal min = rs.getBigDecimal("min_num");
        BigDecimal max = rs.getBigDecimal("max_num");
        return new Campo(rs.getObject("campo_id", UUID.class), rs.getString("clave"), rs.getString("etiqueta"),
                rs.getString("ayuda"), TipoCampo.valueOf(rs.getString("tipo")), rs.getBoolean("requerido"),
                leer(rs.getString("requerido_si")), leer(rs.getString("visible_si")), leer(rs.getString("opciones")),
                rs.getString("unidad"), min, max, regla == null ? null : ReglaFecha.valueOf(regla),
                rs.getString("regla_fecha_ref"), rs.getString("moneda_campo"), rs.getInt(C_ORDEN),
                rs.getBoolean(COL_A_VALIDAR));
    }
}
