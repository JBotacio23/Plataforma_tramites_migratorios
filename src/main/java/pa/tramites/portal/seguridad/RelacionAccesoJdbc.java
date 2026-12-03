package pa.tramites.portal.seguridad;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Implementacion JDBC: delega la decision en las funciones SQL, que son las mismas que usan los listados. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class RelacionAccesoJdbc implements RelacionAcceso {

    private final JdbcClient jdbc;

    public RelacionAccesoJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<NivelAcceso> nivelCliente(UUID clienteId) {
        return nivel("select portal.fn_nivel_cliente(:id)", clienteId);
    }

    @Override
    public Optional<NivelAcceso> nivelExpediente(UUID expedienteId) {
        return nivel("select portal.fn_nivel_expediente(:id)", expedienteId);
    }

    private Optional<NivelAcceso> nivel(String sql, UUID id) {
        // La funcion devuelve NULL sin relacion: se lee como lista porque single() no admite valores nulos.
        String valor = jdbc.sql(sql).param("id", id).query((rs, n) -> rs.getString(1)).list().stream()
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        return NivelAcceso.deSql(valor);
    }
}
