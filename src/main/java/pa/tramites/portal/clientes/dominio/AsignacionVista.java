package pa.tramites.portal.clientes.dominio;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Entrada del historial de asignaciones (titular de un cliente, o responsable/revisor de un expediente). */
public record AsignacionVista(
        UUID id,
        TipoAsignacion tipo,
        OffsetDateTime fecha,
        UUID actorId,
        String actorNombre,
        UUID anteriorId,
        String anteriorNombre,
        UUID nuevoId,
        String nuevoNombre,
        String motivo) { }
