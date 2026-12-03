package pa.tramites.portal.integraciones.dominio;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import pa.tramites.portal.integraciones.dominio.ReglasSimulacion.Veredicto;

/**
 * Comparacion de los valores declarados con un REGISTRO FICTICIO guardado (demo del Sprint 6): el primer campo del
 * contrato es la clave del registro y el resto se compara en el orden del contrato. Sin tildes, sin distinguir
 * mayusculas y con espacios colapsados. Si no se puede comparar campo a campo responde Desconocido, nunca
 * "No coincide" (D06).
 */
public final class ComparadorRegistro {

    private static final Pattern MARCAS = Pattern.compile("\\p{M}+");
    private static final Pattern ESPACIOS = Pattern.compile("\\s+");
    private static final Pattern NO_ALFANUMERICO = Pattern.compile("[^A-Za-z0-9]");

    private ComparadorRegistro() { }

    /**
     * @param declarados  valores transmitidos SIN la clave, en el orden del contrato
     * @param registrados valores guardados en el registro ficticio, en el mismo orden
     */
    public static Veredicto comparar(List<String> declarados, List<String> registrados) {
        if (declarados.size() != registrados.size()) {
            return Veredicto.DESCONOCIDO;
        }
        for (int i = 0; i < declarados.size(); i++) {
            if (!texto(declarados.get(i)).equals(texto(registrados.get(i)))) {
                return Veredicto.NO_COINCIDE;
            }
        }
        return Veredicto.COINCIDE;
    }

    /** Texto comparable: sin tildes, mayusculas y espacios simples. */
    public static String texto(String valor) {
        if (valor == null) {
            return "";
        }
        String sinMarcas = MARCAS.matcher(Normalizer.normalize(valor, Normalizer.Form.NFD)).replaceAll("");
        return ESPACIOS.matcher(sinMarcas.trim()).replaceAll(" ").toUpperCase(Locale.ROOT);
    }

    /** Clave de busqueda: solo letras y digitos en mayusculas (igual que la consulta SQL del registro). */
    public static String clave(String valor) {
        return valor == null ? "" : NO_ALFANUMERICO.matcher(valor).replaceAll("").toUpperCase(Locale.ROOT);
    }
}
