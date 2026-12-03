package pa.tramites.portal.notificaciones.app;

import java.util.List;
import java.util.UUID;
import pa.tramites.portal.notificaciones.dominio.Aviso;
import pa.tramites.portal.notificaciones.dominio.Contadores;
import pa.tramites.portal.notificaciones.dominio.Notificacion;
import pa.tramites.portal.notificaciones.dominio.TipoNotificacion;

/** Puerto de persistencia de avisos. Exige transaccion con contexto de bufete (RLS). */
public interface NotificacionRepositorio {

    /** Inserta si no existe (usuario, clave); devuelve true si se creo (deduplicacion, HU-030). */
    boolean insertar(Aviso aviso);

    List<Notificacion> listar(UUID bufeteId, UUID usuarioId, boolean soloNoLeidas, int pagina, int tamano);

    long contar(UUID bufeteId, UUID usuarioId, boolean soloNoLeidas);

    /** Marca como leida un aviso propio; devuelve filas afectadas (0 = no existe o ya estaba leida). */
    int marcarLeida(UUID bufeteId, UUID usuarioId, UUID id);

    boolean existe(UUID bufeteId, UUID usuarioId, UUID id);

    int marcarTodas(UUID bufeteId, UUID usuarioId);

    /** Contadores con los permisos del usuario de la sesion (usa las funciones de relacion). */
    Contadores contadores(UUID bufeteId, UUID usuarioId);

    /** Genera avisos de plazo cercano (responsable y titular) para el bufete del contexto; devuelve los nuevos. */
    int generarAlertasPlazo(UUID bufeteId, int umbralDias);
}
