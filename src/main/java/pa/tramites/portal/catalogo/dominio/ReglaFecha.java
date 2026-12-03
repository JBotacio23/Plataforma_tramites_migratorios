package pa.tramites.portal.catalogo.dominio;

/** Regla de validacion de fechas (CHECK de formulario_campo.regla_fecha). */
public enum ReglaFecha {
    NO_FUTURA,
    FUTURA,
    HOY_O_FUTURA,
    NO_ANTERIOR_A_CAMPO
}
