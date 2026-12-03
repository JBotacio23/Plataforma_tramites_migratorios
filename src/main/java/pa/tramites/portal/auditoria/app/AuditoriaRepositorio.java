package pa.tramites.portal.auditoria.app;

import java.time.OffsetDateTime;
import java.util.UUID;
import pa.tramites.portal.auditoria.dominio.EventoAuditoria;
import pa.tramites.portal.comun.Pagina;

/** Puerto de persistencia de la auditoria (implementado en infra con SQL parametrizado). */
public interface AuditoriaRepositorio {

    /** Filtros opcionales de consulta; los nulos no filtran. */
    record Filtro(UUID actor, String accion, String objetoTipo, UUID objetoId, OffsetDateTime desde,
                  OffsetDateTime hasta, boolean soloPermisos) { }

    /** Inserta por la unica via permitida: portal.registrar_auditoria (SECURITY DEFINER). Devuelve el id del evento. */
    long insertar(UUID bufeteId, String actorTipo, UUID actorId, String accion, String objetoTipo, UUID objetoId,
                  String detalleJson, String ip, UUID correlacion);

    Pagina<EventoAuditoria> listar(Filtro filtro, int pagina, int tamano);

    /** Id del primer evento roto de la cadena del bufete (null = cadena integra). */
    Long primeraRuptura(UUID bufeteId);

    long contar(UUID bufeteId);
}
