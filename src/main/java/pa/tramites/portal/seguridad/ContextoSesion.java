package pa.tramites.portal.seguridad;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Contexto de bufete/usuario/rol del hilo actual. Lo fija {@link ContextoBufeteFilter} a partir de la SESION (nunca de
 * parametros del cliente, HU-110) y lo vuelca {@link TenantTransactionAspect} a la transaccion de BD ({@code app.*}).
 */
public final class ContextoSesion {

    /** Contexto: bufete (nulo para proveedor o sin sesion), usuario y rol de contexto ("MIEMBRO" o "PROVEEDOR"). */
    public record Contexto(UUID bufeteId, UUID usuarioId, String rol) {
        public static final Contexto VACIO = new Contexto(null, null, "");
    }

    private static final ThreadLocal<Contexto> ACTUAL = new ThreadLocal<>();

    private ContextoSesion() { }

    public static void establecer(Contexto contexto) {
        ACTUAL.set(contexto);
    }

    public static void limpiar() {
        ACTUAL.remove();
    }

    public static Contexto actual() {
        Contexto c = ACTUAL.get();
        return c == null ? Contexto.VACIO : c;
    }

    public static UUID bufeteId() {
        return actual().bufeteId();
    }

    public static UUID usuarioId() {
        return actual().usuarioId();
    }

    /** Ejecuta {@code trabajo} con un contexto explicito y restaura el anterior (flujos publicos, semilla). */
    public static <T> T como(Contexto contexto, Supplier<T> trabajo) {
        Contexto anterior = ACTUAL.get();
        ACTUAL.set(contexto);
        try {
            return trabajo.get();
        } finally {
            if (anterior == null) {
                ACTUAL.remove();
            } else {
                ACTUAL.set(anterior);
            }
        }
    }
}
