package pa.tramites.portal.bufete.dominio;

/**
 * Tipo de organizacion (CHECK {@code bufete.tipo_organizacion}). INDIVIDUAL = abogado independiente: un solo abogado
 * principal; la revision independiente la hace un colega invitado con ABOGADO+REVISOR (D05 no cambia).
 */
public enum TipoOrganizacion {
    FIRMA,
    INDIVIDUAL
}
