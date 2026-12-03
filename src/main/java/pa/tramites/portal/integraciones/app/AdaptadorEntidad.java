package pa.tramites.portal.integraciones.app;

import pa.tramites.portal.integraciones.dominio.ModoIntegracion;
import pa.tramites.portal.integraciones.dominio.RespuestaEntidad;
import pa.tramites.portal.integraciones.dominio.SolicitudConsulta;

/**
 * Puerto de un conector con una entidad externa (Tribunal Electoral, Caja de Seguro Social, Registro Publico). Cada
 * implementacion atiende UNA entidad en UN modo ({@link ModoIntegracion#SIMULADO} o {@link ModoIntegracion#REAL}).
 * Se invoca FUERA de toda transaccion de BD y con un timeout impuesto por el servicio. Solo recibe los campos minimos
 * del contrato; devuelve un booleano nulable (D06).
 */
public interface AdaptadorEntidad {

    /** TE, CSS o RP. */
    String entidad();

    /** SIMULADO o REAL. */
    ModoIntegracion modo();

    /** Consulta a la entidad; puede tardar (el servicio la interrumpe al vencer el timeout). */
    RespuestaEntidad consultar(SolicitudConsulta solicitud) throws InterruptedException;
}
