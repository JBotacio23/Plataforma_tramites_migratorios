package pa.tramites.portal.integraciones.dominio;

/** Modo de un conector (CHECK de {@code integracion_config.modo}). Honestidad: sin conexion real, nunca se finge una. */
public enum ModoIntegracion {
    /** No se contacta a la entidad: toda comprobacion queda "Sin conexion". */
    SIN_CONEXION,
    /** Adaptador determinista de demostracion: sus resultados llevan el sello SIMULADO. */
    SIMULADO,
    /** Conector real (F10). */
    REAL
}
