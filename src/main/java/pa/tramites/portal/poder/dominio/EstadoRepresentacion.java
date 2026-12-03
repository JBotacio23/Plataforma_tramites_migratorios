package pa.tramites.portal.poder.dominio;

/** Estado de un poder (CHECK de representacion.estado). "Vencido" NO es un estado: se calcula por fecha (HU-039). */
public enum EstadoRepresentacion {
    EN_REVISION,
    APROBADA,
    RECHAZADA,
    REVOCADA
}
