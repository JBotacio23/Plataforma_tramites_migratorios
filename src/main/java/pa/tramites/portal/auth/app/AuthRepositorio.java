package pa.tramites.portal.auth.app;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pa.tramites.portal.seguridad.Rol;

/**
 * Puerto de persistencia del flujo de autenticacion. Las operaciones previas a la sesion (credenciales, intentos,
 * recuperacion) usan funciones SECURITY DEFINER y NO requieren contexto de bufete.
 */
public interface AuthRepositorio {

    /** Credencial devuelta por {@code portal.fn_credenciales}. */
    record Credencial(boolean proveedor, UUID usuarioId, UUID bufeteId, String nombre, String email,
                      String passwordHash, boolean activo, boolean bufeteActivo, OffsetDateTime bloqueadoHasta,
                      boolean mfaActivo, Set<Rol> roles) { }

    /** Resultado de consumir un token de recuperacion. */
    record Consumo(boolean proveedor, UUID sujetoId, UUID bufeteId) { }

    Optional<Credencial> buscarCredencial(String email);

    void registrarLogin(boolean proveedor, UUID id, boolean exito, int maxIntentos, int bloqueoMinutos);

    void registrarIntento(byte[] emailHash, String ip, boolean exito);

    /** Segundos restantes de bloqueo por intentos fallidos recientes (vacio = no bloqueado). */
    Optional<Long> segundosDeBloqueo(byte[] emailHash, int maxIntentos, int bloqueoMinutos);

    /** Inserta un token de recuperacion (solo su hash) y devuelve la fecha de expiracion. */
    OffsetDateTime insertarRecuperacion(boolean proveedor, UUID sujetoId, byte[] tokenHash, int minutosValidez,
                                        UUID generadoPor);

    Optional<Consumo> consumirRecuperacion(byte[] tokenHash, String nuevoHash);

    int actualizarClaveProveedor(UUID proveedorId, String passwordHash);
}
