package pa.tramites.portal.poder.infra;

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
import pa.tramites.portal.poder.app.AutorizacionConsultaRepositorio;
import pa.tramites.portal.poder.dominio.PoderVistas.Autorizacion;
import pa.tramites.portal.poder.dominio.PoderVistas.Aviso;

/** SQL parametrizado de autorizaciones de consulta y del aviso de privacidad. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class AutorizacionConsultaJdbcRepo implements AutorizacionConsultaRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_ID = "id";

    private static final String SELECT = """
            SELECT a.autorizacion_id, a.cliente_id, a.finalidad, a.base_aplicable, av.version AS aviso_version,
                   encode(av.hash_sha256, 'hex') AS aviso_hash, a.entidades, a.registrada_por,
                   m.nombre_completo AS registrada_nombre, a.registrada_en, host(a.ip_registro) AS ip,
                   a.evidencia_documento_id, a.vigente_hasta, a.revocada_en, a.motivo_revocacion,
                   CASE WHEN a.revocada_en IS NOT NULL THEN 'REVOCADA'
                        WHEN a.vigente_hasta IS NOT NULL AND a.vigente_hasta < portal.fn_hoy() THEN 'VENCIDA'
                        ELSE 'VIGENTE' END AS estado
              FROM portal.autorizacion_consulta a
              JOIN catalogo.aviso_privacidad av ON av.aviso_id = a.aviso_id
              JOIN portal.miembro m ON m.bufete_id = a.bufete_id AND m.usuario_id = a.registrada_por
            """;

    private final JdbcClient jdbc;

    public AutorizacionConsultaJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Aviso> avisoVigente(LocalDate hoy) {
        return jdbc.sql("""
                SELECT aviso_id, version, texto, encode(hash_sha256, 'hex') AS huella, vigente_desde, vigente_hasta
                  FROM catalogo.aviso_privacidad
                 WHERE vigente_desde <= :hoy AND (vigente_hasta IS NULL OR vigente_hasta >= :hoy)
                 ORDER BY vigente_desde DESC LIMIT 1
            """)
                .param("hoy", hoy)
                .query((rs, n) -> new Aviso(rs.getObject("aviso_id", UUID.class), rs.getString("version"),
                        rs.getString("texto"), rs.getString("huella"), rs.getObject("vigente_desde", LocalDate.class),
                        rs.getObject("vigente_hasta", LocalDate.class)))
                .optional();
    }

    @Override
    public void insertar(Nueva n) {
        jdbc.sql("""
                INSERT INTO portal.autorizacion_consulta (autorizacion_id, bufete_id, cliente_id, finalidad,
                       base_aplicable, aviso_id, entidades, registrada_por, ip_registro, evidencia_documento_id,
                       vigente_hasta)
                VALUES (:id, :bufete, :cliente, :finalidad, :base, :aviso, CAST(:entidades AS text[]), :registradaPor,
                        CAST(:ip AS inet), CAST(:evidencia AS uuid), CAST(:vigenteHasta AS date))
            """)
                .param(P_ID, n.id())
                .param(P_BUFETE, n.bufeteId())
                .param("cliente", n.clienteId())
                .param("finalidad", n.finalidad())
                .param("base", n.baseAplicable())
                .param("aviso", n.avisoId())
                .param("entidades", n.entidades().toArray(String[]::new))
                .param("registradaPor", n.registradaPor())
                .param("ip", n.ip())
                .param("evidencia", n.evidenciaDocumentoId())
                .param("vigenteHasta", n.vigenteHasta())
                .update();
    }

    @Override
    public Optional<Autorizacion> buscar(UUID bufeteId, UUID id) {
        return jdbc.sql(SELECT + " WHERE a.bufete_id = :bufete AND a.autorizacion_id = :id")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query(AutorizacionConsultaJdbcRepo::fila)
                .optional();
    }

    @Override
    public List<Autorizacion> deCliente(UUID bufeteId, UUID clienteId) {
        return jdbc.sql(SELECT + " WHERE a.bufete_id = :bufete AND a.cliente_id = :cliente "
                + " ORDER BY a.registrada_en DESC, a.autorizacion_id")
                .param(P_BUFETE, bufeteId)
                .param("cliente", clienteId)
                .query(AutorizacionConsultaJdbcRepo::fila)
                .list();
    }

    @Override
    public int revocar(UUID bufeteId, UUID id, UUID por, String motivo) {
        return jdbc.sql("""
                UPDATE portal.autorizacion_consulta
                   SET revocada_en = now(), revocada_por = :por, motivo_revocacion = :motivo
                 WHERE bufete_id = :bufete AND autorizacion_id = :id AND revocada_en IS NULL
            """)
                .param("por", por)
                .param("motivo", motivo)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .update();
    }

    @Override
    public boolean documentoAccesible(UUID documentoId) {
        return Boolean.TRUE.equals(jdbc.sql("SELECT portal.fn_acceso_documento(:id)")
                .param(P_ID, documentoId)
                .query(Boolean.class)
                .single());
    }

    @Override
    public boolean hayVigente(UUID bufeteId, UUID clienteId, String entidad, LocalDate hoy) {
        return Boolean.TRUE.equals(jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM portal.autorizacion_consulta a
                                WHERE a.bufete_id = :bufete AND a.cliente_id = :cliente AND a.revocada_en IS NULL
                                  AND (a.vigente_hasta IS NULL OR a.vigente_hasta >= :hoy) AND :entidad = ANY (a.entidades))
            """)
                .param(P_BUFETE, bufeteId)
                .param("cliente", clienteId)
                .param("hoy", hoy)
                .param("entidad", entidad)
                .query(Boolean.class)
                .single());
    }

    @Override
    public Optional<UUID> idVigente(UUID bufeteId, UUID clienteId, String entidad, LocalDate hoy) {
        return jdbc.sql("""
                SELECT a.autorizacion_id FROM portal.autorizacion_consulta a
                 WHERE a.bufete_id = :bufete AND a.cliente_id = :cliente AND a.revocada_en IS NULL
                   AND (a.vigente_hasta IS NULL OR a.vigente_hasta >= :hoy) AND :entidad = ANY (a.entidades)
                 ORDER BY a.registrada_en DESC LIMIT 1
            """)
                .param(P_BUFETE, bufeteId)
                .param("cliente", clienteId)
                .param("hoy", hoy)
                .param("entidad", entidad)
                .query(UUID.class)
                .optional();
    }

    private static Autorizacion fila(ResultSet rs, int n) throws SQLException {
        return new Autorizacion(rs.getObject("autorizacion_id", UUID.class), rs.getObject("cliente_id", UUID.class),
                rs.getString("finalidad"), rs.getString("base_aplicable"), rs.getString("aviso_version"),
                rs.getString("aviso_hash"), PoderJdbcRepo.textoArray(rs.getArray("entidades")),
                rs.getObject("registrada_por", UUID.class), rs.getString("registrada_nombre"),
                rs.getObject("registrada_en", OffsetDateTime.class), rs.getString("ip"),
                rs.getObject("evidencia_documento_id", UUID.class), rs.getObject("vigente_hasta", LocalDate.class),
                rs.getString("estado"), rs.getObject("revocada_en", OffsetDateTime.class),
                rs.getString("motivo_revocacion"));
    }
}
