package pa.tramites.portal.seguimiento.dominio;

/**
 * Tipo de actuacion ante el SNM (CHECK de {@code actuacion_snm.tipo}; prueba de paridad en EnumsVsCheckTest). Todas son
 * REGISTROS MANUALES de lo que el abogado hizo o recibio fuera del sistema: la plataforma no envia nada al SNM.
 */
public enum TipoActuacion {
    PRESENTACION("Presentación registrada"),
    EN_TRAMITE("En trámite"),
    CITA("Cita del cliente"),
    NOTIFICACION("Notificación del SNM"),
    RESOLUCION_FAVORABLE("Resolución favorable"),
    RESOLUCION_DESFAVORABLE("Resolución desfavorable"),
    CIERRE("Cierre del seguimiento");

    private final String etiqueta;

    TipoActuacion(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String etiqueta() {
        return etiqueta;
    }
}
