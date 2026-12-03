package pa.tramites.portal.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.AccesoSql.Resultado;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.Escenario.Cuenta;
import pa.tramites.portal.testsupport.PostgresTestSupport;

/**
 * HU-111 / caso de seguridad 3: un identificador que enlaza datos de bufetes distintos es rechazado por la BD
 * (FK compuestas {@code (bufete_id, x_id)}), tanto como tm_app (con RLS) como como duenio (sin RLS).
 */
@Tag("HU-111")
@Tag("HU-116")
class FkCompuestaRechazaOtroBufeteTest {

    private static final String FK = "23503";
    private static Escenario escenario;
    private static UUID bufeteA;
    private static UUID bufeteB;
    private static Cuenta adminA;
    private static Cuenta abogadoB;

    @BeforeAll
    static void preparar() {
        escenario = new Escenario(new Argon2PasswordEncoder(16, 32, 1, 1024, 1));
        bufeteA = escenario.crearBufete("FK A " + UUID.randomUUID());
        bufeteB = escenario.crearBufete("FK B " + UUID.randomUUID());
        adminA = escenario.crearMiembro(bufeteA, "adminA", Rol.ADMINISTRADOR);
        abogadoB = escenario.crearMiembro(bufeteB, "abgB", Rol.ABOGADO);
    }

    private static String codigoComoDuenio(String sql, Object... params) {
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
            return null;
        } catch (SQLException e) {
            return e.getSQLState();
        }
    }

    @Test
    void rolDeUnUsuarioDeBDentroDeAEsRechazadoPorLaFkCompuesta() {
        // Con contexto A y bufete_id=A (pasa RLS) pero el usuario es de B: no existe (A, usuarioB) en miembro.
        Resultado app = AccesoSql.ejecutar(bufeteA, "insert into portal.miembro_rol (usuario_id, bufete_id, rol) values (?, ?, 'AUDITOR')",
                abogadoB.id(), bufeteA);
        assertThat(app.sqlState()).as(app.mensaje()).isEqualTo(FK);
        assertThat(codigoComoDuenio("insert into portal.miembro_rol (usuario_id, bufete_id, rol) values (?, ?, 'AUDITOR')",
                abogadoB.id(), bufeteA)).isEqualTo(FK);
        assertThat(Escenario.contar("select count(*) from portal.miembro_rol where usuario_id = ? and rol = 'AUDITOR'", abogadoB.id()))
                .isZero();
    }

    @Test
    void invitacionCreadaPorUnMiembroDeOtroBufeteEsRechazada() {
        String sql = "insert into portal.invitacion (bufete_id, email, roles, token_hash, expira_en, creada_por) "
                + "values (?, 'x@prueba.invalid', array['ABOGADO'], decode(?, 'hex'), now() + interval '1 day', ?)";
        String hash = "ab".repeat(32);
        assertThat(AccesoSql.ejecutar(bufeteA, sql, bufeteA, hash, abogadoB.id()).sqlState()).isEqualTo(FK);
        assertThat(codigoComoDuenio(sql, bufeteA, hash, abogadoB.id())).isEqualTo(FK);
    }

    @Test
    void invitacionVinculadaAUsuarioDeOtroBufeteEsRechazada() {
        String sql = "insert into portal.invitacion (bufete_id, email, roles, token_hash, expira_en, creada_por, usuario_id) "
                + "values (?, 'y@prueba.invalid', array['ABOGADO'], decode(?, 'hex'), now() + interval '1 day', ?, ?)";
        String hash = "cd".repeat(32);
        assertThat(AccesoSql.ejecutar(bufeteA, sql, bufeteA, hash, adminA.id(), abogadoB.id()).sqlState()).isEqualTo(FK);
        assertThat(codigoComoDuenio(sql, bufeteA, hash, adminA.id(), abogadoB.id())).isEqualTo(FK);
    }

    @Test
    void miembroDeUnBufeteInexistenteEsRechazado() {
        String sql = "insert into portal.miembro (bufete_id, email, nombre_completo, password_hash) "
                + "values (gen_random_uuid(), 'z@prueba.invalid', 'Z', 'x')";
        assertThat(codigoComoDuenio(sql)).isEqualTo(FK);
    }

    @Test
    void conTrasladoDeMiembroEntreBufetesTambienSeRechaza() {
        // Mover a un miembro con roles a otro bufete rompe la FK compuesta de sus roles.
        assertThat(codigoComoDuenio("update portal.miembro set bufete_id = ? where usuario_id = ?", bufeteA, abogadoB.id()))
                .isEqualTo(FK);
        assertThat(Escenario.contar("select count(*) from portal.miembro where usuario_id = ? and bufete_id = ?", abogadoB.id(), bufeteB))
                .isEqualTo(1);
    }

    @Test
    void sinContextoDeBufeteNoSePuedeInsertarNada() {
        Resultado r = AccesoSql.ejecutar(null, "insert into portal.miembro (bufete_id, email, nombre_completo, password_hash) "
                + "values (?, 'w@prueba.invalid', 'W', 'x')", bufeteA);
        assertThat(r.sqlState()).isEqualTo("42501");
        assertThatThrownBy(() -> {
            throw new IllegalStateException(r.mensaje());
        }).hasMessageContaining("row-level security");
    }
}
