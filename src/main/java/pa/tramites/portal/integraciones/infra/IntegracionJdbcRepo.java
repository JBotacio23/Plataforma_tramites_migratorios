package pa.tramites.portal.integraciones.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.integraciones.app.IntegracionRepositorio;
import pa.tramites.portal.integraciones.dominio.ConfigIntegracion;
import pa.tramites.portal.integraciones.dominio.ModoIntegracion;

/** SQL parametrizado de la configuracion de conectores. La RLS del catalogo limita la escritura al proveedor. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class IntegracionJdbcRepo implements IntegracionRepositorio {

    private static final String SELECT = """
            SELECT entidad_codigo, modo, vigencia_dias, timeout_ms, max_intentos, limite_por_minuto, secreto_ref, actualizado_en
              FROM catalogo.integracion_config
            """;

    private final JdbcClient jdbc;

    public IntegracionJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ConfigIntegracion> todas() {
        return jdbc.sql(SELECT + " ORDER BY entidad_codigo").query(IntegracionJdbcRepo::mapear).list();
    }

    @Override
    public Optional<ConfigIntegracion> config(String entidad) {
        return jdbc.sql(SELECT + " WHERE entidad_codigo = :entidad").param("entidad", entidad)
                .query(IntegracionJdbcRepo::mapear).optional();
    }

    @Override
    public Map<String, String> nombres() {
        Map<String, String> m = new LinkedHashMap<>();
        jdbc.sql("SELECT codigo, nombre FROM catalogo.entidad_externa ORDER BY codigo")
                .query((rs, n) -> m.put(rs.getString("codigo"), rs.getString("nombre")))
                .list();
        return m;
    }

    @Override
    public int actualizar(String entidad, ModoIntegracion modo, int vigenciaDias, int timeoutMs, int maxIntentos,
                          int limitePorMinuto, String secretoRef, UUID por) {
        return jdbc.sql("""
                UPDATE catalogo.integracion_config
                   SET modo = :modo, vigencia_dias = :vigencia, timeout_ms = :timeout, max_intentos = :intentos,
                       limite_por_minuto = :limite, secreto_ref = CAST(:secreto AS text), actualizado_por = :por,
                       actualizado_en = now()
                 WHERE entidad_codigo = :entidad
            """)
                .param("modo", modo.name())
                .param("vigencia", vigenciaDias)
                .param("timeout", timeoutMs)
                .param("intentos", maxIntentos)
                .param("limite", limitePorMinuto)
                .param("secreto", secretoRef)
                .param("por", por)
                .param("entidad", entidad)
                .update();
    }

    @Override
    public int simularSiNoConfigurado(String entidad) {
        return jdbc.sql("""
                UPDATE catalogo.integracion_config SET modo = 'SIMULADO', actualizado_en = now()
                 WHERE entidad_codigo = :entidad AND modo = 'SIN_CONEXION' AND actualizado_por IS NULL
            """)
                .param("entidad", entidad)
                .update();
    }

    private static ConfigIntegracion mapear(ResultSet rs, int fila) throws SQLException {
        return new ConfigIntegracion(rs.getString("entidad_codigo"), ModoIntegracion.valueOf(rs.getString("modo")),
                rs.getInt("vigencia_dias"), rs.getInt("timeout_ms"), rs.getInt("max_intentos"),
                rs.getInt("limite_por_minuto"), rs.getString("secreto_ref"),
                rs.getObject("actualizado_en", OffsetDateTime.class));
    }
}
