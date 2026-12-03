package pa.tramites.portal.integraciones.dominio;

import java.time.OffsetDateTime;
import java.util.List;

/** Vistas de los conectores. Ninguna incluye jamas un secreto: solo el NOMBRE de la variable que lo guarda (HU-090). */
public final class IntegracionVistas {

    private IntegracionVistas() { }

    /** Estado publico de un conector (VER-06): SIN CONEXION / SIMULADO / REAL. */
    public record EstadoConector(String entidad, String nombre, ModoIntegracion modo, String etiqueta, boolean simulado,
                                 boolean sinConexion, int vigenciaDias) { }

    /** Configuracion completa para la consola del proveedor (VER-08/09). */
    public record ConfigVista(String entidad, String nombre, ModoIntegracion modo, int vigenciaDias, int timeoutMs,
                              int maxIntentos, int limitePorMinuto, String secretoRef, boolean secretoConfigurado,
                              OffsetDateTime actualizadoEn) { }

    /** Un caso de la prueba de aceptacion de un adaptador (VER-10). */
    public record CasoPrueba(String caso, ClaseRespuesta esperado, ClaseRespuesta obtenido, String resultadoTecnico,
                             boolean correcto) { }

    /** Resultado de la prueba de contrato (no transmite datos reales ni deja registros de consultas). */
    public record ResultadoPrueba(String entidad, ModoIntegracion modo, boolean ejecutada, boolean aprobada, String nota,
                                  List<CasoPrueba> casos) { }
}
