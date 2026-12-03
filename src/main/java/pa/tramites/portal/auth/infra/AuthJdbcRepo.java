package pa.tramites.portal.auth.infra;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auth.app.AuthRepositorio;
import pa.tramites.portal.seguridad.Rol;

/** SQL parametrizado del flujo de autenticacion (funciones SECURITY DEFINER; sin concatenar SQL). */
@Repository
public class AuthJdbcRepo implements AuthRepositorio {
    private static final String T_PROVEEDOR = "PROVEEDOR";


    private final JdbcClient jdbc;

    public AuthJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Credencial> buscarCredencial(String email) {
        return jdbc.sql("SELECT * FROM portal.fn_credenciales(CAST(:email AS citext))")
                .param("email", email)
                .query((rs, n) -> {
                    String[] roles = (String[]) rs.getArray("roles").getArray();
                    Set<Rol> conjunto = Arrays.stream(roles).map(Rol::valueOf).collect(Collectors.toSet());
                    return new Credencial(T_PROVEEDOR.equals(rs.getString("tipo")),
                            rs.getObject("usuario_id", UUID.class), rs.getObject("bufete_id", UUID.class),
                            rs.getString("nombre"), rs.getString("email"), rs.getString("password_hash"),
                            rs.getBoolean("activo"), rs.getBoolean("bufete_activo"),
                            rs.getObject("bloqueado_hasta", OffsetDateTime.class), rs.getBoolean("mfa_activo"),
                            conjunto);
                })
                .optional();
    }

    @Override
    public void registrarLogin(boolean proveedor, UUID id, boolean exito, int maxIntentos, int bloqueoMinutos) {
        jdbc.sql("SELECT portal.fn_registrar_login(:tipo, :id, :exito, :max, :bloqueo)")
                .param("tipo", proveedor ? T_PROVEEDOR : "MIEMBRO")
                .param("id", id)
                .param("exito", exito)
                .param("max", maxIntentos)
                .param("bloqueo", bloqueoMinutos)
                .query((rs, n) -> 1)
                .list();
    }

    @Override
    public void registrarIntento(byte[] emailHash, String ip, boolean exito) {
        jdbc.sql("INSERT INTO portal.intento_login (email_hash, ip, exito) VALUES (:hash, CAST(:ip AS inet), :exito)")
                .param("hash", emailHash)
                .param("ip", ip)
                .param("exito", exito)
                .update();
    }

    @Override
    public Optional<Long> segundosDeBloqueo(byte[] emailHash, int maxIntentos, int bloqueoMinutos) {
        // Fallos recientes desde el ultimo acceso exitoso; si alcanzan el maximo, el bloqueo dura hasta
        // (ultimo fallo + ventana). Uniforme para cuentas existentes e inexistentes (HU-122).
        return jdbc.sql("""
                WITH ultimo_exito AS (
                    SELECT COALESCE(max(ocurrido_en), '-infinity'::timestamptz) AS t
                      FROM portal.intento_login WHERE email_hash = :hash AND exito),
                fallos AS (
                    SELECT count(*) AS n, max(ocurrido_en) AS ultimo
                      FROM portal.intento_login, ultimo_exito
                     WHERE email_hash = :hash AND NOT exito
                       AND ocurrido_en > GREATEST(now() - make_interval(mins => :ventana), ultimo_exito.t))
                SELECT CEIL(EXTRACT(EPOCH FROM (ultimo + make_interval(mins => :ventana) - now())))::bigint AS segundos
                  FROM fallos WHERE n >= :max""")
                .param("hash", emailHash)
                .param("ventana", bloqueoMinutos)
                .param("max", maxIntentos)
                .query(Long.class)
                .optional()
                .filter(s -> s > 0);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public OffsetDateTime insertarRecuperacion(boolean proveedor, UUID sujetoId, byte[] tokenHash, int minutosValidez,
                                               UUID generadoPor) {
        return jdbc.sql("""
                INSERT INTO portal.recuperacion_token (sujeto_tipo, sujeto_id, proposito, token_hash, expira_en, generado_por)
                VALUES (:tipo, :sujeto, 'PASSWORD', :hash, now() + make_interval(mins => :minutos), CAST(:generadoPor AS uuid))
                RETURNING expira_en""")
                .param("tipo", proveedor ? T_PROVEEDOR : "MIEMBRO")
                .param("sujeto", sujetoId)
                .param("hash", tokenHash)
                .param("minutos", minutosValidez)
                .param("generadoPor", generadoPor == null ? null : generadoPor.toString())
                .query(OffsetDateTime.class)
                .single();
    }

    @Override
    public Optional<Consumo> consumirRecuperacion(byte[] tokenHash, String nuevoHash) {
        return jdbc.sql("SELECT * FROM portal.fn_consumir_recuperacion(:hash, :nuevo)")
                .param("hash", tokenHash)
                .param("nuevo", nuevoHash)
                .query((rs, n) -> new Consumo(T_PROVEEDOR.equals(rs.getString("r_tipo")),
                        rs.getObject("r_id", UUID.class), rs.getObject("r_bufete", UUID.class)))
                .optional();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int actualizarClaveProveedor(UUID proveedorId, String passwordHash) {
        return jdbc.sql("UPDATE portal.proveedor_usuario SET password_hash = :hash WHERE proveedor_id = :id")
                .param("hash", passwordHash)
                .param("id", proveedorId)
                .update();
    }
}
