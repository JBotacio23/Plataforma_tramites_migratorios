package pa.tramites.portal.integraciones.dominio;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reglas DETERMINISTAS de los adaptadores simulados (perfil demo y pruebas), para que la demostracion sea predecible:
 * <ol>
 *   <li>Tokens (sin distinguir mayusculas) en CUALQUIER valor transmitido: {@code TIMEOUT} (agota el plazo),
 *       {@code LENTO} (la entidad tarda mas que el timeout configurado), {@code ERROR} (falla de red),
 *       {@code SINCONTRATO} (sin contrato), {@code LIMITE} (limite del proveedor), {@code NOAUTORIZADO}.</li>
 *   <li>Si no hay token, decide el ULTIMO valor que contenga digitos y su ultimo digito: {@code 0} = respuesta nula
 *       (Desconocido), par = Coincide, impar = No coincide.</li>
 *   <li>Sin ningun digito = Desconocido.</li>
 *   <li>{@code DEMORA} en cualquier valor: la entidad responde tras la mitad del plazo (no cambia el veredicto).</li>
 * </ol>
 */
public final class ReglasSimulacion {

    /** Veredicto simulado antes de convertirlo en respuesta tecnica. */
    public enum Veredicto { COINCIDE, NO_COINCIDE, DESCONOCIDO, TIMEOUT, LENTO, ERROR_RED, SIN_CONTRATO, LIMITE, NO_AUTORIZADO }

    private static final List<String[]> TOKENS = List.of(
            new String[] {"TIMEOUT", "TIMEOUT"}, new String[] {"LENTO", "LENTO"}, new String[] {"ERROR", "ERROR_RED"},
            new String[] {"SINCONTRATO", "SIN_CONTRATO"}, new String[] {"LIMITE", "LIMITE"},
            new String[] {"NOAUTORIZADO", "NO_AUTORIZADO"});

    private ReglasSimulacion() { }

    /** Veredicto para los valores transmitidos, en el orden en que el contrato los define. */
    public static Veredicto veredicto(List<String> valoresEnOrden) {
        for (String valor : valoresEnOrden) {
            String mayus = valor == null ? "" : valor.toUpperCase(Locale.ROOT);
            for (String[] t : TOKENS) {
                if (mayus.contains(t[0])) {
                    return Veredicto.valueOf(t[1]);
                }
            }
        }
        for (int i = valoresEnOrden.size() - 1; i >= 0; i--) {
            String valor = valoresEnOrden.get(i);
            int ultimo = ultimoDigito(valor);
            if (ultimo >= 0) {
                if (ultimo == 0) {
                    return Veredicto.DESCONOCIDO;
                }
                return ultimo % 2 == 0 ? Veredicto.COINCIDE : Veredicto.NO_COINCIDE;
            }
        }
        return Veredicto.DESCONOCIDO;
    }

    public static Veredicto veredicto(Map<String, String> parametros, List<String> ordenDeCampos) {
        return veredicto(ordenDeCampos.stream().map(k -> parametros.getOrDefault(k, "")).toList());
    }

    private static int ultimoDigito(String valor) {
        if (valor == null) {
            return -1;
        }
        for (int i = valor.length() - 1; i >= 0; i--) {
            char c = valor.charAt(i);
            if (Character.isDigit(c)) {
                return Character.digit(c, 10);
            }
        }
        return -1;
    }
}
