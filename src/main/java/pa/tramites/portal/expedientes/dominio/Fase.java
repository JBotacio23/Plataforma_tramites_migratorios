package pa.tramites.portal.expedientes.dominio;

/** Fase interna del expediente (CHECK de expediente.fase). Atributo SEPARADO del seguimiento externo; no existe "Rechazado". */
public enum Fase {
    BORRADOR,
    EN_REVISION_INTERNA,
    REQUIERE_SUBSANACION,
    LISTO_PARA_PRESENTAR
}
