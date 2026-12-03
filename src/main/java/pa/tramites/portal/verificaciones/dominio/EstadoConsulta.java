package pa.tramites.portal.verificaciones.dominio;

/** Estado de una comprobacion (CHECK de {@code consulta_externa.estado}; prueba de paridad en EnumsVsCheckTest). */
public enum EstadoConsulta {
    PENDIENTE("Pendiente"),
    COINCIDE("Coincide"),
    NO_COINCIDE("No coincide"),
    DESCONOCIDO("Desconocido"),
    SIN_CONEXION("Sin conexión"),
    CADUCADA("Caducada"),
    INVALIDADA("Invalidada: cambiaron los datos");

    private final String etiqueta;

    EstadoConsulta(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String etiqueta() {
        return etiqueta;
    }
}
