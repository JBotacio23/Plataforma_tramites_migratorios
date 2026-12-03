package pa.tramites.portal.integraciones.dominio;

/**
 * Clasificacion D06 de la respuesta de un adaptador: UNICO lugar donde se decide que es "No coincide". Solo una
 * respuesta tecnicamente valida y negativa lo es; un fallo de red, un timeout, un limite del proveedor o la falta de
 * contrato JAMAS se convierten en "No coincide".
 */
public enum ClaseRespuesta {
    COINCIDE,
    NO_COINCIDE,
    DESCONOCIDO,
    SIN_CONEXION;

    public static ClaseRespuesta de(RespuestaEntidad r) {
        if (r == null || r.tecnico() == null) {
            return SIN_CONEXION;
        }
        return switch (r.tecnico()) {
            case OK -> r.coincide() == null ? DESCONOCIDO : (r.coincide() ? COINCIDE : NO_COINCIDE);
            case SIN_CONTRATO -> DESCONOCIDO;
            case TIMEOUT, ERROR_RED, LIMITE_PROVEEDOR, NO_AUTORIZADO -> SIN_CONEXION;
        };
    }
}
