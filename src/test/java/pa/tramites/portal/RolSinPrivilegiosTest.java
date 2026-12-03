package pa.tramites.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.PostgresTestSupport;

/** HU-114/115: el rol de la aplicacion no es superusuario, no omite RLS y no es duenio de nada. */
@Tag("HU-114")
@Tag("HU-115")
class RolSinPrivilegiosTest {

    @Test
    void tmAppNoEsSuperusuarioNiOmiteRls() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery(
                        "select rolsuper, rolbypassrls, rolcreatedb, rolcreaterole "
                                + "from pg_roles where rolname = current_user")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getBoolean("rolsuper")).as("rolsuper").isFalse();
            assertThat(rs.getBoolean("rolbypassrls")).as("rolbypassrls").isFalse();
            assertThat(rs.getBoolean("rolcreatedb")).as("rolcreatedb").isFalse();
            assertThat(rs.getBoolean("rolcreaterole")).as("rolcreaterole").isFalse();
        }
    }

    @Test
    void tmAppNoEsDuenioDeLaBdNiDeEsquemasNiPuedeCrearObjetos() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection();
                Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery(
                    "select count(*) from pg_namespace n join pg_roles r on r.oid = n.nspowner "
                            + "where r.rolname = current_user")) {
                rs.next();
                assertThat(rs.getInt(1)).as("esquemas propios").isZero();
            }
            assertThatThrownBy(() -> st.execute("create table portal.intruso(id int)"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("permission denied");
            assertThatThrownBy(() -> st.execute("create schema intruso"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("permission denied");
        }
    }

    @Test
    void esquemasPertenecenAlOwnerYV1CreoLasFunciones() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery(
                        "select count(*) from pg_namespace n join pg_roles r on r.oid = n.nspowner "
                                + "where n.nspname in ('portal','catalogo') and r.rolname = 'tm_owner'")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(2);
        }
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery(
                        "select count(*) from pg_proc p join pg_namespace n on n.oid = p.pronamespace "
                                + "where n.nspname = 'portal' and p.proname in "
                                + "('ctx_bufete','ctx_usuario','ctx_es_proveedor','habilitar_rls')")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(4);
        }
    }

    @Test
    void tmAppNoPuedeInvocarHabilitarRls() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection();
                Statement st = c.createStatement()) {
            assertThatThrownBy(() -> st.execute("select portal.habilitar_rls('pg_class'::regclass)"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("permission denied");
        }
    }

    @Test
    void scriptDeComprobacionDeRolesYRlsPasaComoTmApp() throws Exception {
        String sql = Files.readString(Path.of("docker", "postgres", "01-comprobar-rls.sql"), StandardCharsets.UTF_8);
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection();
                Statement st = c.createStatement()) {
            assertThatCode(() -> st.execute(sql)).as("el script lanza excepcion si la configuracion es insegura").doesNotThrowAnyException();
        }
    }
}
