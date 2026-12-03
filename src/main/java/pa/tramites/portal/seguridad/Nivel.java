package pa.tramites.portal.seguridad;

/**
 * Nivel de una celda de la matriz. P permitido, C condicionado (la condicion la decide AutorizacionRecurso por
 * relacion/estado), A alcance acotado, R restringido (sin la capacidad ordinaria), N no permitido.
 */
public enum Nivel {
    P("Permitido", true),
    C("Condicionado", true),
    A("Alcance acotado", true),
    R("Restringido", false),
    N("No permitido", false);

    private final String etiqueta;
    private final boolean concedeCapacidad;

    Nivel(String etiqueta, boolean concedeCapacidad) {
        this.etiqueta = etiqueta;
        this.concedeCapacidad = concedeCapacidad;
    }

    public String etiqueta() {
        return etiqueta;
    }

    /** True si el rol tiene la capacidad (P, C o A); la condicion fina se resuelve por recurso. */
    public boolean concedeCapacidad() {
        return concedeCapacidad;
    }
}
