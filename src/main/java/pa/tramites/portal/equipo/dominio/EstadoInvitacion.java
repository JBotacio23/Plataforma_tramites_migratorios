package pa.tramites.portal.equipo.dominio;

/** Estados de una invitacion (CHECK {@code invitacion.estado}; paridad probada por EnumsVsCheckTest). */
public enum EstadoInvitacion {
    PENDIENTE,
    ACEPTADA,
    CADUCADA,
    REVOCADA
}
