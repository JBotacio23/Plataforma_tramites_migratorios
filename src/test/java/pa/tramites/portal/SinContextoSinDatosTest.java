package pa.tramites.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.PostgresTestSupport;

/**
 * HU-110/111/114/115: con RLS FORCE, tm_app solo ve filas del bufete del contexto transaccional;
 * sin contexto ve 0 filas y no puede insertar. El contexto (is_local=true) no se filtra entre conexiones.
 */
@Tag("HU-110")
@Tag("HU-111")
@Tag("HU-114")
@Tag("HU-115")
class SinContextoSinDatosTest {

    private static final String TABLA = "portal.prueba_rls_f0";
    private static final UUID BUFETE_A = UUID.randomUUID();
    private static final UUID BUFETE_B = UUID.randomUUID();

    @BeforeAll
    static void prepararTabla() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection();
                Statement st = c.createStatement()) {
            st.execute("drop table if exists " + TABLA);
            st.execute("create table " + TABLA + " (id uuid primary key default gen_random_uuid(), "
                    + "bufete_id uuid not null, dato text not null)");
            st.execute("select portal.habilitar_rls('" + TABLA + "'::regclass)");
            st.execute("grant select, insert on " + TABLA + " to tm_app");
        }
        insertarComoApp(BUFETE_A, "dato-A");
        insertarComoApp(BUFETE_B, "dato-B");
    }

    @AfterAll
    static void limpiar() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection();
                Statement st = c.createStatement()) {
            st.execute("drop table if exists " + TABLA);
        }
    }

    private static void insertarComoApp(UUID bufete, String dato) throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection()) {
            c.setAutoCommit(false);
            fijarContexto(c, bufete);
            try (PreparedStatement ps = c.prepareStatement(
                    "insert into " + TABLA + "(bufete_id, dato) values (?, ?)")) {
                ps.setObject(1, bufete);
                ps.setString(2, dato);
                ps.executeUpdate();
            }
            c.commit();
        }
    }

    private static void fijarContexto(Connection c, UUID bufete) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("select set_config('app.bufete_id', ?, true)")) {
            ps.setString(1, bufete.toString());
            ps.execute();
        }
    }

    private static int contarFilas(Connection c) throws SQLException {
        try (Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("select count(*) from " + TABLA)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Test
    void sinContextoSeVenCeroFilas() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection()) {
            assertThat(contarFilas(c)).isZero();
        }
    }

    @Test
    void conContextoSoloSeVenFilasDelPropioBufete() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection()) {
            c.setAutoCommit(false);
            fijarContexto(c, BUFETE_A);
            assertThat(contarFilas(c)).isEqualTo(1);
            try (Statement st = c.createStatement();
                    ResultSet rs = st.executeQuery("select dato from " + TABLA)) {
                rs.next();
                assertThat(rs.getString(1)).isEqualTo("dato-A");
            }
            c.rollback();
            fijarContexto(c, BUFETE_B);
            try (Statement st = c.createStatement();
                    ResultSet rs = st.executeQuery("select dato from " + TABLA)) {
                rs.next();
                assertThat(rs.getString(1)).isEqualTo("dato-B");
            }
            c.rollback();
        }
    }

    @Test
    void sinContextoNoSePuedeInsertar() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection();
                Statement st = c.createStatement()) {
            assertThatThrownBy(() -> st.execute(
                    "insert into " + TABLA + "(bufete_id, dato) values ('" + BUFETE_A + "', 'x')"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("row-level security");
        }
    }

    @Test
    void noSePuedeInsertarEnOtroBufeteDistintoDelContexto() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection()) {
            c.setAutoCommit(false);
            fijarContexto(c, BUFETE_A);
            try (Statement st = c.createStatement()) {
                assertThatThrownBy(() -> st.execute(
                        "insert into " + TABLA + "(bufete_id, dato) values ('" + BUFETE_B + "', 'x')"))
                        .isInstanceOf(SQLException.class)
                        .hasMessageContaining("row-level security");
            }
            c.rollback();
        }
    }

    @Test
    void elContextoTransaccionalNoSeFiltraEntreTransaccionesDeLaMismaConexion() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection()) {
            c.setAutoCommit(false);
            fijarContexto(c, BUFETE_A);
            assertThat(contarFilas(c)).isEqualTo(1);
            c.commit(); // is_local=true => el contexto muere con la transaccion
            assertThat(contarFilas(c)).as("misma conexion, nueva transaccion").isZero();
            c.commit();
        }
    }

    @Test
    void ownerTambienEstaSujetoARlsPorForce() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection()) {
            assertThat(contarFilas(c)).as("FORCE ROW LEVEL SECURITY aplica tambien al duenio").isZero();
        }
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery(
                        "select relrowsecurity, relforcerowsecurity from pg_class "
                                + "where oid = '" + TABLA + "'::regclass")) {
            rs.next();
            assertThat(rs.getBoolean(1)).isTrue();
            assertThat(rs.getBoolean(2)).isTrue();
        }
    }
}
