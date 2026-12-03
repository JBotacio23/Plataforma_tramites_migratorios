package pa.tramites.portal.expedientes.dominio;

/** Seguimiento externo ante el SNM (CHECK de expediente.seguimiento). Registro manual; nada se envia al SNM. */
public enum Seguimiento {
    NO_PRESENTADO,
    PRESENTADO,
    EN_TRAMITE,
    RESUELTO_FAVORABLE,
    RESUELTO_DESFAVORABLE,
    CERRADO
}
