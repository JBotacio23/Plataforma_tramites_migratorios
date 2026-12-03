package pa.tramites.portal.equipo.dominio;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import pa.tramites.portal.seguridad.Rol;

/**
 * Integrante del bufete (usuario del personal). Nunca incluye el hash de contrasena ni secretos 2FA.
 *
 * @param idoneidadVigente true si hay fuente de idoneidad registrada y no vencida (la administracion no la crea)
 */
public record Miembro(
        UUID id,
        String email,
        String nombre,
        List<Rol> roles,
        boolean activo,
        String idoneidadRef,
        LocalDate idoneidadVigenteHasta,
        boolean idoneidadVigente,
        boolean mfaActivo,
        boolean bloqueado,
        OffsetDateTime ultimoAcceso,
        int revision) { }
