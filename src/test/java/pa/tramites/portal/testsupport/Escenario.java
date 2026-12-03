package pa.tramites.portal.testsupport;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import pa.tramites.portal.seguridad.Rol;

/**
 * Datos de prueba creados DIRECTAMENTE en BD como duenio (tm_owner) con SQL parametrizado, sin pasar por la API.
 * Todas las cuentas comparten una clave aleatoria por ejecucion (no es un secreto del proyecto).
 */
public final class Escenario {

    /** Cuenta de prueba (miembro o proveedor). */
    public record Cuenta(UUID id, UUID bufeteId, String email, String clave, Set<Rol> roles) { }

    private final String clave = UUID.randomUUID().toString();
    private final String hash;

    public Escenario(PasswordEncoder encoder) {
        this.hash = encoder.encode(clave);
    }

    public String clave() {
        return clave;
    }

    public String hashDeClave() {
        return hash;
    }

    public UUID crearBufete(String razonSocial) {
        UUID id = UUID.randomUUID();
        ejecutar("INSERT INTO portal.bufete (bufete_id, razon_social, modo) VALUES (?, ?, 'DEMOSTRACION')", id, razonSocial);
        return id;
    }

    public Cuenta crearMiembro(UUID bufeteId, String prefijo, Rol... roles) {
        UUID id = UUID.randomUUID();
        String email = prefijo + "-" + id.toString().substring(0, 8) + "@prueba.invalid";
        ejecutar("INSERT INTO portal.miembro (usuario_id, bufete_id, email, nombre_completo, password_hash) "
                + "VALUES (?, ?, ?::citext, ?, ?)", id, bufeteId, email, "Persona " + prefijo, hash);
        Set<Rol> conjunto = new LinkedHashSet<>(Arrays.asList(roles));
        // Un solo INSERT multifila: los triggers de roles validan el conjunto final al confirmar.
        StringBuilder sql = new StringBuilder("INSERT INTO portal.miembro_rol (usuario_id, bufete_id, rol) VALUES ");
        Object[] params = new Object[conjunto.size() * 3];
        int i = 0;
        for (Rol r : conjunto) {
            sql.append(i == 0 ? "(?, ?, ?)" : ", (?, ?, ?)");
            params[i * 3] = id;
            params[i * 3 + 1] = bufeteId;
            params[i * 3 + 2] = r.name();
            i++;
        }
        ejecutar(sql.toString(), params);
        return new Cuenta(id, bufeteId, email, clave, conjunto);
    }

    public Cuenta crearProveedor(String prefijo) {
        UUID id = UUID.randomUUID();
        String email = prefijo + "-" + id.toString().substring(0, 8) + "@proveedor.invalid";
        ejecutar("INSERT INTO portal.proveedor_usuario (proveedor_id, email, nombre, password_hash) VALUES (?, ?::citext, ?, ?)",
                id, email, "Proveedor " + prefijo, hash);
        return new Cuenta(id, null, email, clave, Set.of(Rol.PROVEEDOR));
    }

    /** Igual que {@link #liberarPaso2fa(String)}, para pruebas fuera de este paquete. */
    public static void liberarPaso2faPublico(String email) {
        liberarPaso2fa(email);
    }

    /** Solo pruebas: olvida el ultimo paso TOTP aceptado de una cuenta. */
    static void liberarPaso2fa(String email) {
        ejecutar("UPDATE portal.miembro SET mfa_ultimo_paso = NULL WHERE email = ?::citext", email);
        ejecutar("UPDATE portal.proveedor_usuario SET mfa_ultimo_paso = NULL WHERE email = ?::citext", email);
    }

    public static void ejecutar(String sql, Object... params) {
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Consulta escalar como duenio. */
    public static Object escalar(String sql, Object... params) {
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getObject(1) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public static long contar(String sql, Object... params) {
        Object v = escalar(sql, params);
        return v == null ? 0 : ((Number) v).longValue();
    }
}
