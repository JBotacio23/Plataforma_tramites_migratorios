package pa.tramites.portal.integraciones.infra;

import pa.tramites.portal.integraciones.app.AdaptadorEntidad;
import pa.tramites.portal.integraciones.dominio.ModoIntegracion;
import pa.tramites.portal.integraciones.dominio.RespuestaEntidad;
import pa.tramites.portal.integraciones.dominio.ResultadoTecnico;
import pa.tramites.portal.integraciones.dominio.SolicitudConsulta;

/**
 * Marcador del conector REAL de una entidad (F10): todavia no hay contrato ni credenciales, asi que NUNCA inventa una
 * respuesta; devuelve "sin contrato" y la comprobacion queda en Desconocido.
 */
public class AdaptadorRealPendiente implements AdaptadorEntidad {

    private final String entidad;

    public AdaptadorRealPendiente(String entidad) {
        this.entidad = entidad;
    }

    @Override
    public String entidad() {
        return entidad;
    }

    @Override
    public ModoIntegracion modo() {
        return ModoIntegracion.REAL;
    }

    @Override
    public RespuestaEntidad consultar(SolicitudConsulta solicitud) {
        return RespuestaEntidad.fallo(ResultadoTecnico.SIN_CONTRATO, "ADAPTADOR_REAL_NO_IMPLEMENTADO");
    }
}
