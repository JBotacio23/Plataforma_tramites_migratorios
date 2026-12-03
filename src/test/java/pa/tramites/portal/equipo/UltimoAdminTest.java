package pa.tramites.portal.equipo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.Escenario.Cuenta;
import pa.tramites.portal.testsupport.PostgresTestSupport;

/** HU-159/160: el bufete nunca queda sin administrador activo; reglas de roles tambien en BD (defensa en profundidad). */
@Tag("HU-159")
@Tag("HU-160")
class UltimoAdminTest {

    private static Escenario escenario;

    @BeforeAll
    static void preparar() {
        escenario = new Escenario(new Argon2PasswordEncoder(16, 32, 1, 1024, 1));
    }

    private static String sqlState(String sql, Object... params) {
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
            return null;
        } catch (SQLException e) {
            assertThat(e.getMessage()).isNotBlank();
            return e.getSQLState() + ":" + e.getMessage();
        }
    }

    @Test
    void noSeBorraNiDesactivaAlUnicoAdministradorActivo() {
        UUID b = escenario.crearBufete("Ultimo " + UUID.randomUUID());
        Cuenta unico = escenario.crearMiembro(b, "admin", Rol.ADMINISTRADOR);
        escenario.crearMiembro(b, "abg", Rol.ABOGADO);
        assertThat(sqlState("delete from portal.miembro_rol where usuario_id = ? and rol = 'ADMINISTRADOR'", unico.id()))
                .startsWith("23514").contains("ULTIMO_ADMINISTRADOR");
        assertThat(sqlState("update portal.miembro set activo = false where usuario_id = ?", unico.id()))
                .startsWith("23514").contains("ULTIMO_ADMINISTRADOR");
        assertThat(sqlState("update portal.miembro_rol set rol = 'ABOGADO' where usuario_id = ?", unico.id()))
                .startsWith("23514");
        // Tambien como tm_app con contexto del bufete.
        assertThat(AccesoSql.ejecutar(b, "delete from portal.miembro_rol where usuario_id = ? and rol = 'ADMINISTRADOR'", unico.id())
                .mensaje()).contains("ULTIMO_ADMINISTRADOR");
        assertThat(Escenario.contar("select count(*) from portal.miembro_rol where usuario_id = ? and rol = 'ADMINISTRADOR'", unico.id()))
                .isEqualTo(1);
    }

    @Test
    void conOtroAdministradorActivoSiSePuedeYAlQuedarUnoSeBloquea() {
        UUID b = escenario.crearBufete("Dos admins " + UUID.randomUUID());
        Cuenta uno = escenario.crearMiembro(b, "admin1", Rol.ADMINISTRADOR);
        Cuenta dos = escenario.crearMiembro(b, "admin2", Rol.ADMINISTRADOR);
        assertThat(sqlState("update portal.miembro set activo = false where usuario_id = ?", uno.id())).isNull();
        assertThat(sqlState("update portal.miembro set activo = false where usuario_id = ?", dos.id())).startsWith("23514");
        // Un administrador inactivo no cuenta: reactivar a 'uno' permite luego desactivar a 'dos'.
        assertThat(sqlState("update portal.miembro set activo = true where usuario_id = ?", uno.id())).isNull();
        assertThat(sqlState("update portal.miembro set activo = false where usuario_id = ?", dos.id())).isNull();
    }

    @Test
    void desactivarAUnNoAdministradorNuncaDisparaLaRegla() {
        UUID b = escenario.crearBufete("Sin admin " + UUID.randomUUID()); // bufete recien creado, aun sin administrador
        Cuenta abg = escenario.crearMiembro(b, "abg", Rol.ABOGADO);
        assertThat(sqlState("update portal.miembro set activo = false where usuario_id = ?", abg.id())).isNull();
    }

    @Test
    void reglasDeRolesEnBdAsistenteYAuditorExclusivosRevisorExigeAbogado() throws SQLException {
        UUID b = escenario.crearBufete("Roles BD " + UUID.randomUUID());
        Cuenta admin = escenario.crearMiembro(b, "admin", Rol.ADMINISTRADOR);
        Cuenta abg = escenario.crearMiembro(b, "abg", Rol.ABOGADO);
        Cuenta asi = escenario.crearMiembro(b, "asi", Rol.ASISTENTE);

        assertThat(sqlState("insert into portal.miembro_rol (usuario_id, bufete_id, rol) values (?, ?, 'ABOGADO')", asi.id(), b))
                .startsWith("23514").contains("ROLES_INVALIDOS");
        assertThat(sqlState("insert into portal.miembro_rol (usuario_id, bufete_id, rol) values (?, ?, 'AUDITOR')", abg.id(), b))
                .startsWith("23514").contains("ROLES_INVALIDOS");
        assertThat(sqlState("insert into portal.miembro_rol (usuario_id, bufete_id, rol) values (?, ?, 'REVISOR')", admin.id(), b))
                .startsWith("23514").contains("REVISOR exige");
        assertThat(sqlState("insert into portal.miembro_rol (usuario_id, bufete_id, rol) values (?, ?, 'REVISOR')", abg.id(), b))
                .isNull();
        // Quitar ABOGADO a quien es REVISOR deja un REVISOR sin ABOGADO: rechazado.
        assertThat(sqlState("delete from portal.miembro_rol where usuario_id = ? and rol = 'ABOGADO'", abg.id()))
                .startsWith("23514");
        // Reemplazar el conjunto completo en una transaccion es valido (se valida al confirmar).
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection(); Statement st = c.createStatement()) {
            c.setAutoCommit(false);
            st.execute("delete from portal.miembro_rol where usuario_id = '" + abg.id() + "'");
            st.execute("insert into portal.miembro_rol (usuario_id, bufete_id, rol) values ('" + abg.id() + "', '" + b + "', 'REVISOR')");
            st.execute("insert into portal.miembro_rol (usuario_id, bufete_id, rol) values ('" + abg.id() + "', '" + b + "', 'ABOGADO')");
            c.commit();
        }
        assertThat(Escenario.contar("select count(*) from portal.miembro_rol where usuario_id = ?", abg.id())).isEqualTo(2);
        assertThatThrownBy(() -> {
            try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection(); Statement st = c.createStatement()) {
                st.execute("insert into portal.miembro_rol (usuario_id, bufete_id, rol) values ('" + admin.id() + "', '" + b
                        + "', 'NO_EXISTE')");
            }
        }).hasMessageContaining("miembro_rol_rol_check");
    }
}
