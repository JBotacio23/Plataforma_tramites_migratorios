package pa.tramites.portal.revision.dominio;

/** Tipo de decision del revisor (CHECK de {@code decision_revision.tipo}; prueba de paridad en EnumsVsCheckTest). */
public enum TipoDecisionRevision {
    ACEPTAR_DOCUMENTO,
    OBSERVAR_DOCUMENTO,
    APROBAR_EXPEDIENTE,
    OBSERVAR_EXPEDIENTE
}
