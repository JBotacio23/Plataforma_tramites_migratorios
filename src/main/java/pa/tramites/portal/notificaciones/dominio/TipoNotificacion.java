package pa.tramites.portal.notificaciones.dominio;

/** Tipos de aviso (literales del CHECK de {@code notificacion.tipo}; prueba de paridad en EnumsVsCheckTest). */
public enum TipoNotificacion {
    PLAZO_CERCANO,
    ASIGNACION,
    REVISION_SOLICITADA,
    DECISION_REVISION,
    PODER_PENDIENTE,
    COMPROBACION_CADUCADA,
    CUARENTENA,
    LICENCIA,
    SISTEMA
}
