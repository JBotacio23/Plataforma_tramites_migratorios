package pa.tramites.portal.integraciones.infra;

import java.sql.Array;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pa.tramites.portal.integraciones.app.RegistroFicticioRepositorio;

/**
 * Lectura del registro ficticio. SIN {@code @Transactional}: el adaptador se invoca fuera de toda transaccion y esta
 * lectura corre en autocommit, sin retener conexion ni bloqueos durante la llamada simulada.
 */
@Repository
public class RegistroFicticioJdbcRepo implements RegistroFicticioRepositorio {

    private final JdbcClient jdbc;

    public RegistroFicticioJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<List<String>> valores(String entidad, String verificacionTipo, String claveNormalizada) {
        return jdbc.sql("""
                SELECT valores
                  FROM catalogo.registro_ficticio
                 WHERE entidad_codigo = :entidad
                   AND verificacion_tipo = :tipo
                   AND upper(regexp_replace(clave, '[^A-Za-z0-9]', '', 'g')) = :clave
                """)
                .param("entidad", entidad)
                .param("tipo", verificacionTipo)
                .param("clave", claveNormalizada)
                .query((rs, n) -> {
                    Array a = rs.getArray("valores");
                    return Arrays.asList((String[]) a.getArray());
                })
                .optional();
    }
}
