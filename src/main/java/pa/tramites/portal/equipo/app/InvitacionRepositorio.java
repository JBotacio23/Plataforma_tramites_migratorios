package pa.tramites.portal.equipo.app;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pa.tramites.portal.equipo.dominio.InvitacionBufete;
import pa.tramites.portal.seguridad.Rol;

/** Puerto de persistencia de invitaciones. */
public interface InvitacionRepositorio {

    /** Datos publicos de una invitacion encontrada por token (via funcion SECURITY DEFINER). */
    record PorToken(UUID invitacionId, UUID bufeteId, String razonSocial, String email, Set<Rol> roles,
                    String estado, boolean vigente, OffsetDateTime expiraEn) { }

    /** Inserta y devuelve la fecha de expiracion calculada por la BD. */
    OffsetDateTime insertar(UUID id, UUID bufeteId, String email, Set<Rol> roles, byte[] tokenHash,
                            UUID creadaPor, UUID creadaPorProveedor, int diasValidez);

    List<InvitacionBufete> listar(UUID bufeteId);

    Optional<InvitacionBufete> buscar(UUID bufeteId, UUID id);

    boolean existePendiente(UUID bufeteId, String email);

    /** Marca CADUCADA las invitaciones PENDIENTES vencidas de ese correo (libera el indice unico parcial). */
    int caducarVencidas(UUID bufeteId, String email);

    /** Revoca solo si esta PENDIENTE; devuelve filas afectadas. */
    int revocar(UUID bufeteId, UUID id);

    /** Reserva atomica (PENDIENTE y vigente -> ACEPTADA); devuelve 1 si la reservo este llamador. */
    int reservarAceptacion(UUID bufeteId, UUID id);

    void vincularUsuario(UUID bufeteId, UUID id, UUID usuarioId);

    Optional<PorToken> buscarPorToken(byte[] tokenHash);

    boolean emailEnUso(String email);
}
