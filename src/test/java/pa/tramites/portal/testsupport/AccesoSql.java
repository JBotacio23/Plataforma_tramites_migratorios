package pa.tramites.portal.testsupport;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/**
 * Acceso directo a BD COMO tm_app (el rol de la aplicacion, con RLS) con contexto transaccional opcional. Cada llamada
 * corre en su propia transaccion que se REVIERTE, de modo que las pruebas no dejan datos ni contexto en el pool.
 */
public final class AccesoSql {

    private AccesoSql() { }

    /** Resultado de ejecutar una sentencia: filas afectadas o error de BD (SQLSTATE y mensaje). */
    public record Resultado(int filas, String sqlState, String mensaje) {
        public boolean fallo() {
            return sqlState != null;
        }
    }

    private static void fijar(Connection c, UUID bufete, String rol) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "select set_config('app.bufete_id', ?, true), set_config('app.usuario_id', '', true), "
                        + "set_config('app.rol', ?, true)")) {
            ps.setString(1, bufete == null ? "" : bufete.toString());
            ps.setString(2, rol == null ? "" : rol);
            ps.execute();
        }
    }

    /** Cuenta filas de una consulta {@code select count(*)} con el contexto dado. */
    public static long contar(UUID bufete, String sql, Object... params) {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection()) {
            c.setAutoCommit(false);
            try {
                fijar(c, bufete, "MIEMBRO");
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    for (int i = 0; i < params.length; i++) {
                        ps.setObject(i + 1, params[i]);
                    }
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        return rs.getLong(1);
                    }
                }
            } finally {
                c.rollback();
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Ejecuta DML/DDL con el contexto dado y devuelve filas afectadas o el error (siempre revierte). */
    public static Resultado ejecutarComo(UUID bufete, String rol, String sql, Object... params) {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection()) {
            c.setAutoCommit(false);
            try {
                fijar(c, bufete, rol);
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    for (int i = 0; i < params.length; i++) {
                        ps.setObject(i + 1, params[i]);
                    }
                    int filas = ps.execute() ? 0 : ps.getUpdateCount();
                    // Fuerza la comprobacion de restricciones diferidas antes de revertir.
                    try (var st = c.createStatement()) {
                        st.execute("set constraints all immediate");
                    }
                    return new Resultado(filas, null, null);
                }
            } catch (SQLException e) {
                return new Resultado(0, e.getSQLState(), e.getMessage());
            } finally {
                c.rollback();
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public static Resultado ejecutar(UUID bufete, String sql, Object... params) {
        return ejecutarComo(bufete, "MIEMBRO", sql, params);
    }
}
