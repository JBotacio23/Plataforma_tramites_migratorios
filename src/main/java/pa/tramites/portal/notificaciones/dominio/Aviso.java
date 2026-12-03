package pa.tramites.portal.notificaciones.dominio;

import java.util.UUID;

/** Aviso a crear para un usuario; {@code claveDedup} evita repetir el mismo evento (HU-030). */
public record Aviso(UUID bufeteId, UUID destinatario, TipoNotificacion tipo, String titulo, String cuerpo, String refTipo,
                    UUID refId, String claveDedup) { }
