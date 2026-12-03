package pa.tramites.portal.clientes.dominio;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalizacion de identidad (HU-003) y utilidades de busqueda. El pasaporte se normaliza igual que el trigger de BD
 * ({@code upper(regexp_replace(pasaporte, '[^A-Za-z0-9]', '', 'g'))}); el RUEX en mayusculas sin espacios sobrantes.
 */
public final class NormalizadorIdentidad {

    private static final Pattern NO_ALFANUMERICO = Pattern.compile("[^A-Za-z0-9]");
    private static final Pattern RUEX_VALIDO = Pattern.compile("^[A-Z0-9][A-Z0-9\\-/ ]{2,29}$");
    /** Maximo de palabras de la busqueda por nombre. */
    private static final int MAX_TOKENS = 5;

    private NormalizadorIdentidad() { }

    public static String pasaporte(String valor) {
        return valor == null ? "" : NO_ALFANUMERICO.matcher(valor).replaceAll("").toUpperCase(Locale.ROOT);
    }

    /** RUEX normalizado o {@code null} si esta vacio (nunca se inventa). */
    public static String ruex(String valor) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        return valor.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    public static boolean ruexValido(String normalizado) {
        return normalizado != null && RUEX_VALIDO.matcher(normalizado).matches();
    }

    /** Palabras de busqueda con los comodines de LIKE escapados (la barra invertida es el escape por defecto). */
    public static String[] tokens(String q) {
        if (q == null || q.isBlank()) {
            return new String[0];
        }
        return java.util.Arrays.stream(q.trim().split("\\s+"))
                .limit(MAX_TOKENS)
                .map(t -> t.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"))
                .toArray(String[]::new);
    }
}
