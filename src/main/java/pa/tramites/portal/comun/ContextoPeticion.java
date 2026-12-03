package pa.tramites.portal.comun;

import java.util.UUID;

/** Datos de la peticion en curso (correlacion e IP de origen) para logs y auditoria. */
public final class ContextoPeticion {

    /** Correlacion e IP de la peticion. */
    public record Datos(UUID correlacion, String ip) { }

    private static final ThreadLocal<Datos> ACTUAL = new ThreadLocal<>();

    private ContextoPeticion() { }

    public static void establecer(Datos datos) {
        ACTUAL.set(datos);
    }

    public static void limpiar() {
        ACTUAL.remove();
    }

    public static UUID correlacion() {
        Datos d = ACTUAL.get();
        return d == null ? null : d.correlacion();
    }

    public static String ip() {
        Datos d = ACTUAL.get();
        return d == null ? null : d.ip();
    }
}
