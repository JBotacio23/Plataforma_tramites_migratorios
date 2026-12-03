package pa.tramites.portal.auditoria.dominio;

/** Tipos de actor de un evento (CHECK {@code auditoria_evento.actor_tipo}; paridad probada por EnumsVsCheckTest). */
public enum ActorTipo {
    MIEMBRO,
    PROVEEDOR,
    SISTEMA
}
