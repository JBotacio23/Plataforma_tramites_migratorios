package pa.tramites.portal.documentos.dominio;

/** Estado de seguridad de un documento (CHECK de documento.estado_seguridad). Solo DISPONIBLE llega al navegador. */
public enum EstadoSeguridad {
    CUARENTENA,
    DISPONIBLE,
    RECHAZADO
}
