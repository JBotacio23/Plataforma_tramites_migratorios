package pa.tramites.portal.integraciones.dominio;

/** Resultado tecnico de un intento (CHECK de {@code consulta_intento.resultado_tecnico}). */
public enum ResultadoTecnico {
    OK,
    TIMEOUT,
    ERROR_RED,
    SIN_CONTRATO,
    LIMITE_PROVEEDOR,
    NO_AUTORIZADO
}
