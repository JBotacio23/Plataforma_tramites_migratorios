package pa.tramites.portal.integraciones.dominio;

/**
 * Respuesta de un adaptador (D06): {@code coincide} es un booleano NULABLE y solo tiene sentido con
 * {@code tecnico == OK}. Un fallo tecnico jamas se interpreta como "No coincide".
 */
public record RespuestaEntidad(Boolean coincide, ResultadoTecnico tecnico, String referencia, String codigoError) {

    public static RespuestaEntidad ok(Boolean coincide, String referencia) {
        return new RespuestaEntidad(coincide, ResultadoTecnico.OK, referencia, null);
    }

    public static RespuestaEntidad fallo(ResultadoTecnico tecnico, String codigoError) {
        return new RespuestaEntidad(null, tecnico, null, codigoError);
    }
}
