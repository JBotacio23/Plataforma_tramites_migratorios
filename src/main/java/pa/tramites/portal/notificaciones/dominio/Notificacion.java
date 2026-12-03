package pa.tramites.portal.notificaciones.dominio;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Aviso dentro del portal para un usuario. {@code leida} se deriva de {@code leidaEn}. */
public record Notificacion(
        UUID id,
        TipoNotificacion tipo,
        String titulo,
        String cuerpo,
        String refTipo,
        UUID refId,
        boolean leida,
        OffsetDateTime leidaEn,
        OffsetDateTime creadaEn) { }
