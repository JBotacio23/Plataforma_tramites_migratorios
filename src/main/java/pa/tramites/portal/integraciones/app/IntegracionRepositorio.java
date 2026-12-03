package pa.tramites.portal.integraciones.app;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.integraciones.dominio.ConfigIntegracion;
import pa.tramites.portal.integraciones.dominio.ModoIntegracion;

/** Puerto de persistencia de la configuracion de conectores (catalogo; escritura solo con contexto de proveedor). */
public interface IntegracionRepositorio {

    List<ConfigIntegracion> todas();

    Optional<ConfigIntegracion> config(String entidad);

    /** Nombre legible de cada entidad (TE, CSS, RP). */
    java.util.Map<String, String> nombres();

    /** Actualiza la configuracion; devuelve filas afectadas (0 = entidad inexistente). */
    int actualizar(String entidad, ModoIntegracion modo, int vigenciaDias, int timeoutMs, int maxIntentos,
                   int limitePorMinuto, String secretoRef, UUID por);

    /** Marca el modo SIMULADO solo si nadie configuro el conector todavia (semilla de demostracion). */
    int simularSiNoConfigurado(String entidad);
}
