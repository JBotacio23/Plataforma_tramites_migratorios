package pa.tramites.portal.comun;

import java.util.List;

/** Respuesta paginada estandar: {@code {items, page, size, total}} (total calculado tras permisos y filtros). */
public record Pagina<T>(List<T> items, int page, int size, long total) {

    public static final int TAMANO_MAXIMO = 100;

    /** Normaliza pagina y tamano (size entre 1 y 100). */
    public static int tamano(int size) {
        return Math.min(Math.max(size, 1), TAMANO_MAXIMO);
    }

    public static int pagina(int page) {
        return Math.max(page, 0);
    }
}
