package pa.tramites.portal.semilla.infra;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.semilla.app.SemillaRepositorio;

/** SQL de la cuenta del proveedor (RLS: solo con contexto app.rol = PROVEEDOR). */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class SemillaJdbcRepo implements SemillaRepositorio {

    private final JdbcClient jdbc;

    public SemillaJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UUID> buscarProveedor(String email) {
        return jdbc.sql("SELECT proveedor_id FROM portal.proveedor_usuario WHERE email = CAST(:email AS citext)")
                .param("email", email)
                .query(UUID.class)
                .optional();
    }

    @Override
    public void insertarProveedor(UUID id, String email, String nombre, String passwordHash) {
        jdbc.sql("""
                INSERT INTO portal.proveedor_usuario (proveedor_id, email, nombre, password_hash)
                VALUES (:id, CAST(:email AS citext), :nombre, :hash)""")
                .param("id", id)
                .param("email", email)
                .param("nombre", nombre)
                .param("hash", passwordHash)
                .update();
    }
}
