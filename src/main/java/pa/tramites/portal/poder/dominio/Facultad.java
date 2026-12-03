package pa.tramites.portal.poder.dominio;

/**
 * Facultades que un poder puede conferir (literales del CHECK de representacion.facultades). Configuracion "A validar":
 * no constituye interpretacion legal; la ampliacion de la lista es una decision de producto (ADR-004).
 */
public enum Facultad {
    PRESENTAR_SOLICITUD,
    APORTAR_DOCUMENTOS,
    RECIBIR_NOTIFICACIONES,
    DESISTIR_TRAMITE,
    RETIRAR_RESOLUCION
}
