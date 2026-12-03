package pa.tramites.portal.integraciones.dominio;

import java.time.OffsetDateTime;

/**
 * Configuracion de un conector (tabla {@code catalogo.integracion_config}). {@code secretoRef} es el NOMBRE de la variable
 * de entorno que guarda el secreto: el secreto nunca vive en BD ni viaja por la API (HU-090).
 */
public record ConfigIntegracion(String entidad, ModoIntegracion modo, int vigenciaDias, int timeoutMs, int maxIntentos,
                                int limitePorMinuto, String secretoRef, OffsetDateTime actualizadoEn) { }
