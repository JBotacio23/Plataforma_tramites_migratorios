package pa.tramites.portal.equipo.dominio;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import pa.tramites.portal.seguridad.Rol;

/** Invitacion de un solo uso. {@code estado} ya refleja la caducidad (PENDIENTE vencida se informa CADUCADA). */
public record InvitacionBufete(
        UUID id,
        String email,
        List<Rol> roles,
        EstadoInvitacion estado,
        OffsetDateTime creadaEn,
        OffsetDateTime expiraEn,
        OffsetDateTime aceptadaEn) { }
