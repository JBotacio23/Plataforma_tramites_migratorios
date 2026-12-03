package pa.tramites.portal.notificaciones.dominio;

/**
 * Contadores de la campana y del tablero (NOT-04), calculados con los permisos del usuario: solo cuentan los
 * expedientes a los que el usuario tiene acceso por relacion.
 *
 * @param noLeidas   avisos sin leer del usuario
 * @param vencidos   expedientes visibles, no cerrados, con fecha limite anterior a hoy
 * @param enRevision expedientes visibles en fase EN_REVISION_INTERNA
 */
public record Contadores(long noLeidas, long vencidos, long enRevision) { }
