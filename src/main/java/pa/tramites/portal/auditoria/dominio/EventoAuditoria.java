package pa.tramites.portal.auditoria.dominio;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** Evento de la bitacora append-only con hash encadenado (el hash no se expone a la UI). */
public record EventoAuditoria(
        long id,
        UUID bufeteId,
        String actorTipo,
        UUID actorId,
        String accion,
        String objetoTipo,
        UUID objetoId,
        Map<String, Object> detalle,
        String ip,
        UUID correlacion,
        OffsetDateTime ocurridoEn) { }
