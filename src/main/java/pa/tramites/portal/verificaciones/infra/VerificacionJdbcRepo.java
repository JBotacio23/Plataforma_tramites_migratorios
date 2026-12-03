package pa.tramites.portal.verificaciones.infra;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.verificaciones.app.VerificacionRepositorio;
import pa.tramites.portal.verificaciones.dominio.EstadoConsulta;
import pa.tramites.portal.verificaciones.dominio.OrigenConsulta;

/** SQL parametrizado de comprobaciones. La visibilidad por id se decide en SQL con {@code fn_nivel_expediente}. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class VerificacionJdbcRepo implements VerificacionRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_CONSULTA = "consulta";
    private static final String P_VERSION = "version";
    private static final String P_REQUISITO = "requisito";
    private static final String P_EXPEDIENTE = "expediente";

    private static final String SELECT_CONSULTA = """
            SELECT c.consulta_id, c.requisito_id, c.version_id, c.expediente_id, rd.codigo AS req_codigo,
                   rd.nombre AS req_nombre, c.entidad_codigo, rd.verificacion_tipo, c.parametros_hash, c.datos_revision,
                   c.estado, c.coincide, c.origen, c.referencia, c.autorizacion_id, c.vigente, c.consultada_en,
                   c.valida_hasta, c.invalidada_motivo, c.estado_previo, c.fuente_manual, c.registrada_por,
                   m.nombre_completo AS registrada_nombre,
                   (SELECT count(*) FROM portal.consulta_intento i
                     WHERE i.bufete_id = c.bufete_id AND i.consulta_id = c.consulta_id
                       AND i.resultado_tecnico <> 'LIMITE_PROVEEDOR')::int AS intentos
              FROM portal.consulta_externa c
              JOIN portal.requisito_expediente re ON re.bufete_id = c.bufete_id AND re.requisito_id = c.requisito_id
              JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
              JOIN portal.miembro m ON m.bufete_id = c.bufete_id AND m.usuario_id = c.registrada_por
            """;

    private static final String SELECT_REQUISITO = """
            SELECT re.requisito_id, v.version_id, v.numero, v.estado AS version_estado, v.datos_revision, e.expediente_id,
                   e.cliente_id, e.responsable_id, rd.codigo, rd.nombre, rd.entidad_codigo, rd.verificacion_tipo,
                   rd.parametros_campos, rd.obligatorio, re.aplica
              FROM portal.requisito_expediente re
              JOIN portal.expediente_version v ON v.bufete_id = re.bufete_id AND v.version_id = re.version_id
              JOIN portal.expediente e ON e.bufete_id = v.bufete_id AND e.expediente_id = v.expediente_id
                                      AND e.version_actual_id = v.version_id
              JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
             WHERE re.bufete_id = :bufete AND e.expediente_id = :expediente AND rd.tipo = 'VERIFICACION'
            """;

    private final JdbcClient jdbc;

    public VerificacionJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<RequisitoVer> requisito(UUID bufeteId, UUID expedienteId, UUID requisitoId) {
        return jdbc.sql(SELECT_REQUISITO + " AND re.requisito_id = :requisito")
                .param(P_BUFETE, bufeteId)
                .param(P_EXPEDIENTE, expedienteId)
                .param(P_REQUISITO, requisitoId)
                .query(VerificacionJdbcRepo::requisitoVer)
                .optional();
    }

    @Override
    public List<RequisitoVer> requisitos(UUID bufeteId, UUID expedienteId) {
        return jdbc.sql(SELECT_REQUISITO + " ORDER BY rd.orden, rd.codigo")
                .param(P_BUFETE, bufeteId)
                .param(P_EXPEDIENTE, expedienteId)
                .query(VerificacionJdbcRepo::requisitoVer)
                .list();
    }

    @Override
    public Optional<ConsultaFila> consulta(UUID bufeteId, UUID consultaId) {
        return jdbc.sql(SELECT_CONSULTA + " WHERE c.bufete_id = :bufete AND c.consulta_id = :consulta "
                + " AND portal.fn_nivel_expediente(c.expediente_id) IS NOT NULL")
                .param(P_BUFETE, bufeteId)
                .param(P_CONSULTA, consultaId)
                .query(VerificacionJdbcRepo::consultaFila)
                .optional();
    }

    @Override
    public Optional<ConsultaFila> vigenteDe(UUID bufeteId, UUID requisitoId) {
        return jdbc.sql(SELECT_CONSULTA + " WHERE c.bufete_id = :bufete AND c.requisito_id = :requisito AND c.vigente")
                .param(P_BUFETE, bufeteId)
                .param(P_REQUISITO, requisitoId)
                .query(VerificacionJdbcRepo::consultaFila)
                .optional();
    }

    @Override
    public List<ConsultaFila> vigentesDeVersion(UUID bufeteId, UUID versionId) {
        return jdbc.sql(SELECT_CONSULTA + " WHERE c.bufete_id = :bufete AND c.version_id = :version AND c.vigente "
                + " ORDER BY rd.orden, rd.codigo")
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, versionId)
                .query(VerificacionJdbcRepo::consultaFila)
                .list();
    }

    @Override
    public List<ConsultaFila> historial(UUID bufeteId, UUID requisitoId) {
        return jdbc.sql(SELECT_CONSULTA + " WHERE c.bufete_id = :bufete AND c.requisito_id = :requisito "
                + " ORDER BY c.consultada_en DESC, c.consulta_id")
                .param(P_BUFETE, bufeteId)
                .param(P_REQUISITO, requisitoId)
                .query(VerificacionJdbcRepo::consultaFila)
                .list();
    }

    @Override
    public int desvigentar(UUID bufeteId, UUID requisitoId) {
        return jdbc.sql("UPDATE portal.consulta_externa SET vigente = false "
                + " WHERE bufete_id = :bufete AND requisito_id = :requisito AND vigente")
                .param(P_BUFETE, bufeteId)
                .param(P_REQUISITO, requisitoId)
                .update();
    }

    @Override
    public void insertar(Nueva n) {
        jdbc.sql("""
                INSERT INTO portal.consulta_externa (consulta_id, bufete_id, expediente_id, version_id, requisito_id,
                       entidad_codigo, parametros_hash, datos_revision, coincide, estado, origen, referencia,
                       autorizacion_id, valida_hasta, fuente_manual, registrada_por)
                VALUES (:id, :bufete, :expediente, :version, :requisito, :entidad, :hash, :revision,
                        CAST(:coincide AS boolean), :estado, :origen, CAST(:referencia AS text), CAST(:autorizacion AS uuid),
                        CAST(:valida AS date), CAST(:fuente AS text), :por)
            """)
                .param("id", n.id())
                .param(P_BUFETE, n.bufeteId())
                .param(P_EXPEDIENTE, n.expedienteId())
                .param(P_VERSION, n.versionId())
                .param(P_REQUISITO, n.requisitoId())
                .param("entidad", n.entidad())
                .param("hash", n.parametrosHash())
                .param("revision", n.datosRevision())
                .param("coincide", n.coincide())
                .param("estado", n.estado().name())
                .param("origen", n.origen().name())
                .param("referencia", n.referencia())
                .param("autorizacion", n.autorizacionId())
                .param("valida", n.validaHasta())
                .param("fuente", n.fuenteManual())
                .param("por", n.registradaPor())
                .update();
    }

    @Override
    public int fijarPendiente(UUID bufeteId, UUID consultaId) {
        return jdbc.sql("""
                UPDATE portal.consulta_externa SET estado = 'PENDIENTE', consultada_en = now()
                 WHERE bufete_id = :bufete AND consulta_id = :consulta AND vigente
                   AND estado IN ('DESCONOCIDO', 'SIN_CONEXION', 'PENDIENTE')
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_CONSULTA, consultaId)
                .update();
    }

    @Override
    public int aplicarRespuesta(UUID bufeteId, UUID consultaId, EstadoConsulta estado, Boolean coincide,
                                OrigenConsulta origen, String referencia, LocalDate validaHasta, int datosRevision) {
        return jdbc.sql("""
                UPDATE portal.consulta_externa
                   SET estado = :estado, coincide = CAST(:coincide AS boolean), origen = :origen,
                       referencia = CAST(:referencia AS text), valida_hasta = CAST(:valida AS date),
                       datos_revision = GREATEST(datos_revision, :revision), consultada_en = now()
                 WHERE bufete_id = :bufete AND consulta_id = :consulta AND estado = 'PENDIENTE'
            """)
                .param("estado", estado.name())
                .param("coincide", coincide)
                .param("origen", origen.name())
                .param("referencia", referencia)
                .param("valida", validaHasta)
                .param("revision", datosRevision)
                .param(P_BUFETE, bufeteId)
                .param(P_CONSULTA, consultaId)
                .update();
    }

    @Override
    public int invalidar(UUID bufeteId, UUID consultaId, String motivo) {
        return jdbc.sql("""
                UPDATE portal.consulta_externa
                   SET estado_previo = estado, estado = 'INVALIDADA', coincide = NULL, invalidada_en = now(),
                       invalidada_motivo = :motivo
                 WHERE bufete_id = :bufete AND consulta_id = :consulta AND estado <> 'INVALIDADA'
            """)
                .param("motivo", motivo)
                .param(P_BUFETE, bufeteId)
                .param(P_CONSULTA, consultaId)
                .update();
    }

    @Override
    public int sincronizarRevision(UUID bufeteId, UUID consultaId, int datosRevision) {
        return jdbc.sql("""
                UPDATE portal.consulta_externa SET datos_revision = :revision
                 WHERE bufete_id = :bufete AND consulta_id = :consulta AND estado <> 'INVALIDADA' AND datos_revision < :revision
            """)
                .param("revision", datosRevision)
                .param(P_BUFETE, bufeteId)
                .param(P_CONSULTA, consultaId)
                .update();
    }

    @Override
    public int numeroIntento(UUID bufeteId, UUID consultaId) {
        return jdbc.sql("SELECT COALESCE(max(numero), 0) + 1 FROM portal.consulta_intento "
                + " WHERE bufete_id = :bufete AND consulta_id = :consulta")
                .param(P_BUFETE, bufeteId)
                .param(P_CONSULTA, consultaId)
                .query(Integer.class)
                .single();
    }

    @Override
    public void insertarIntento(UUID bufeteId, UUID consultaId, int numero, UUID correlacion, OffsetDateTime inicio,
                                OffsetDateTime fin, String resultadoTecnico, String codigoError, boolean simulado) {
        jdbc.sql("""
                INSERT INTO portal.consulta_intento (bufete_id, consulta_id, numero, correlacion, inicio, fin,
                       resultado_tecnico, codigo_error, simulado)
                VALUES (:bufete, :consulta, :numero, :correlacion, :inicio, :fin, :tecnico, CAST(:error AS text), :simulado)
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_CONSULTA, consultaId)
                .param("numero", numero)
                .param("correlacion", correlacion)
                .param("inicio", inicio)
                .param("fin", fin)
                .param("tecnico", resultadoTecnico)
                .param("error", codigoError)
                .param("simulado", simulado)
                .update();
    }

    @Override
    public List<IntentoFila> intentos(UUID bufeteId, UUID consultaId) {
        return jdbc.sql("""
                SELECT numero, correlacion, inicio, fin, resultado_tecnico, codigo_error, simulado
                  FROM portal.consulta_intento WHERE bufete_id = :bufete AND consulta_id = :consulta ORDER BY numero
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_CONSULTA, consultaId)
                .query((rs, n) -> new IntentoFila(rs.getInt("numero"), rs.getObject("correlacion", UUID.class),
                        rs.getObject("inicio", OffsetDateTime.class), rs.getObject("fin", OffsetDateTime.class),
                        rs.getString("resultado_tecnico"), rs.getString("codigo_error"), rs.getBoolean("simulado")))
                .list();
    }

    @Override
    public List<Caducada> caducarVencidas(UUID bufeteId) {
        return jdbc.sql("""
                WITH c AS (
                    UPDATE portal.consulta_externa
                       SET estado_previo = estado, estado = 'CADUCADA', coincide = NULL
                     WHERE bufete_id = :bufete AND vigente AND estado = 'COINCIDE'
                       AND valida_hasta IS NOT NULL AND valida_hasta < portal.fn_hoy()
                    RETURNING consulta_id, expediente_id, requisito_id)
                SELECT c.consulta_id, c.expediente_id, e.codigo, e.responsable_id, rd.nombre
                  FROM c
                  JOIN portal.expediente e ON e.bufete_id = :bufete AND e.expediente_id = c.expediente_id
                  JOIN portal.requisito_expediente re ON re.bufete_id = :bufete AND re.requisito_id = c.requisito_id
                  JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
            """)
                .param(P_BUFETE, bufeteId)
                .query((rs, n) -> new Caducada(rs.getObject("consulta_id", UUID.class),
                        rs.getObject("expediente_id", UUID.class), rs.getString("codigo"),
                        rs.getObject("responsable_id", UUID.class), rs.getString("nombre")))
                .list();
    }

    @Override
    public int copiarVigentes(UUID bufeteId, UUID versionOrigen, UUID versionNueva, UUID por) {
        return jdbc.sql("""
                INSERT INTO portal.consulta_externa (bufete_id, expediente_id, version_id, requisito_id, entidad_codigo,
                       parametros_hash, datos_revision, coincide, estado, origen, referencia, autorizacion_id, vigente,
                       consultada_en, valida_hasta, fuente_manual, copiada_de_consulta_id, registrada_por)
                SELECT c.bufete_id, c.expediente_id, :nueva, rn.requisito_id, c.entidad_codigo, c.parametros_hash,
                       vn.datos_revision, true, 'COINCIDE', c.origen, c.referencia, c.autorizacion_id, true,
                       c.consultada_en, c.valida_hasta, c.fuente_manual, c.consulta_id, c.registrada_por
                  FROM portal.consulta_externa c
                  JOIN portal.requisito_expediente ro ON ro.bufete_id = c.bufete_id AND ro.requisito_id = c.requisito_id
                  JOIN portal.requisito_expediente rn ON rn.bufete_id = c.bufete_id AND rn.version_id = :nueva
                                                    AND rn.requisito_def_id = ro.requisito_def_id AND rn.aplica
                  JOIN portal.expediente_version vn ON vn.bufete_id = c.bufete_id AND vn.version_id = :nueva
                 WHERE c.bufete_id = :bufete AND c.version_id = :origen AND c.vigente AND c.estado = 'COINCIDE'
                   AND (c.valida_hasta IS NULL OR c.valida_hasta >= portal.fn_hoy())
            """)
                .param("nueva", versionNueva)
                .param("origen", versionOrigen)
                .param(P_BUFETE, bufeteId)
                .update();
    }

    // ===== mapeo =====

    private static RequisitoVer requisitoVer(ResultSet rs, int fila) throws SQLException {
        return new RequisitoVer(rs.getObject("requisito_id", UUID.class), rs.getObject("version_id", UUID.class),
                rs.getInt("numero"), EstadoVersion.valueOf(rs.getString("version_estado")), rs.getInt("datos_revision"),
                rs.getObject("expediente_id", UUID.class), rs.getObject("cliente_id", UUID.class),
                rs.getObject("responsable_id", UUID.class), rs.getString("codigo"), rs.getString("nombre"),
                rs.getString("entidad_codigo"), rs.getString("verificacion_tipo"), texto(rs.getArray("parametros_campos")),
                rs.getBoolean("obligatorio"), rs.getBoolean("aplica"));
    }

    private static ConsultaFila consultaFila(ResultSet rs, int fila) throws SQLException {
        String previo = rs.getString("estado_previo");
        return new ConsultaFila(rs.getObject("consulta_id", UUID.class), rs.getObject("requisito_id", UUID.class),
                rs.getObject("version_id", UUID.class), rs.getObject("expediente_id", UUID.class),
                rs.getString("req_codigo"), rs.getString("req_nombre"), rs.getString("entidad_codigo"),
                rs.getString("verificacion_tipo"), rs.getBytes("parametros_hash"), rs.getInt("datos_revision"),
                EstadoConsulta.valueOf(rs.getString("estado")), (Boolean) rs.getObject("coincide"),
                OrigenConsulta.valueOf(rs.getString("origen")), rs.getString("referencia"),
                rs.getObject("autorizacion_id", UUID.class), rs.getBoolean("vigente"),
                rs.getObject("consultada_en", OffsetDateTime.class), rs.getObject("valida_hasta", LocalDate.class),
                rs.getString("invalidada_motivo"), previo == null ? null : EstadoConsulta.valueOf(previo),
                rs.getString("fuente_manual"), rs.getObject("registrada_por", UUID.class),
                rs.getString("registrada_nombre"), rs.getInt("intentos"));
    }

    private static List<String> texto(Array arreglo) throws SQLException {
        if (arreglo == null) {
            return List.of();
        }
        return Arrays.stream((Object[]) arreglo.getArray()).map(String::valueOf).toList();
    }
}
