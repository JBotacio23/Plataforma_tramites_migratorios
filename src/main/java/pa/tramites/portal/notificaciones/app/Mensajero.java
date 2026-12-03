package pa.tramites.portal.notificaciones.app;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Puerto de entrega de mensajes salientes con enlace de un solo uso (invitaciones, recuperacion). G-05: no hay canal
 * externo garantizado; la entrega por defecto es PANTALLA (el administrador ve y copia el enlace UNA vez) y se guarda
 * una copia CIFRADA que se purga al expirar. El enlace nunca se escribe en logs (HU-123).
 */
public interface Mensajero {

    /** Tipos de mensaje (valores del CHECK de {@code mensaje_saliente.tipo}). */
    enum Tipo { INVITACION, RECUPERACION, MFA_RESET }

    /** Registra el mensaje y devuelve su identificador. */
    UUID entregar(UUID bufeteId, Tipo tipo, String destinatario, String enlace, OffsetDateTime expiraEn);
}
