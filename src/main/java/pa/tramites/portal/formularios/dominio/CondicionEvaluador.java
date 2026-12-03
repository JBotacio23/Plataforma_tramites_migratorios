package pa.tramites.portal.formularios.dominio;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evaluador de condiciones del catalogo (visible_si, requerido_si, aplica_si): un subconjunto RESTRINGIDO de JSON-logic,
 * sin {@code eval} ni expresiones arbitrarias. Una condicion es:
 * <ul>
 *   <li>hoja {@code {"campo":"x","op":"EQ","valor":"V"}} con operadores EQ, NE, IN, NOT_IN, GT, GTE, LT, LTE,
 *       CONTIENE (multiseleccion), VACIO y NO_VACIO;</li>
 *   <li>compuesta {@code {"todos":[...]}}, {@code {"alguno":[...]}} o {@code {"no":{...}}}.</li>
 * </ul>
 * Una condicion ausente es verdadera. Una condicion mal formada se considera falsa y se registra (nunca se ejecuta).
 */
public final class CondicionEvaluador {

    private static final Logger LOG = LoggerFactory.getLogger(CondicionEvaluador.class);
    private static final String K_TODOS = "todos";
    private static final String K_ALGUNO = "alguno";
    private static final String K_NO = "no";
    private static final String K_CAMPO = "campo";
    private static final String K_OP = "op";
    private static final String K_VALOR = "valor";

    private CondicionEvaluador() { }

    /** True si la condicion se cumple con los valores dados (los campos ausentes cuentan como vacios). */
    public static boolean evaluar(JsonNode condicion, Map<String, Object> datos) {
        if (condicion == null || condicion.isNull() || condicion.isMissingNode()) {
            return true;
        }
        if (!condicion.isObject()) {
            return invalida(condicion);
        }
        if (condicion.has(K_TODOS)) {
            return coleccion(condicion.get(K_TODOS), datos, true);
        }
        if (condicion.has(K_ALGUNO)) {
            return coleccion(condicion.get(K_ALGUNO), datos, false);
        }
        if (condicion.has(K_NO)) {
            return !evaluar(condicion.get(K_NO), datos);
        }
        if (condicion.hasNonNull(K_CAMPO) && condicion.hasNonNull(K_OP)) {
            return hoja(condicion, datos);
        }
        return invalida(condicion);
    }

    private static boolean coleccion(JsonNode lista, Map<String, Object> datos, boolean todos) {
        if (lista == null || !lista.isArray() || lista.isEmpty()) {
            return invalida(lista);
        }
        for (JsonNode hijo : lista) {
            if (evaluar(hijo, datos) != todos) {
                return !todos;
            }
        }
        return todos;
    }

    private static boolean hoja(JsonNode c, Map<String, Object> datos) {
        Object dato = datos.get(c.get(K_CAMPO).asText());
        JsonNode valor = c.get(K_VALOR);
        return switch (c.get(K_OP).asText()) {
            case "EQ" -> igual(dato, valor);
            case "NE" -> !igual(dato, valor);
            case "IN" -> perteneceA(dato, valor);
            case "NOT_IN" -> !perteneceA(dato, valor);
            case "GT" -> comparar(dato, valor, 1, false);
            case "GTE" -> comparar(dato, valor, 1, true);
            case "LT" -> comparar(dato, valor, -1, false);
            case "LTE" -> comparar(dato, valor, -1, true);
            case "CONTIENE" -> contiene(dato, valor);
            case "VACIO" -> vacio(dato);
            case "NO_VACIO" -> !vacio(dato);
            default -> invalida(c);
        };
    }

    /** True si el catalogo definio una condicion (no es nula ni JSON null). */
    public static boolean tieneCondicion(JsonNode condicion) {
        return condicion != null && !condicion.isNull() && !condicion.isMissingNode();
    }

    /** True si el valor esta ausente, en blanco o es una lista vacia. */
    public static boolean vacio(Object dato) {
        if (dato == null) {
            return true;
        }
        if (dato instanceof CharSequence texto) {
            return texto.toString().isBlank();
        }
        return dato instanceof List<?> lista && lista.isEmpty();
    }

    private static boolean igual(Object dato, JsonNode valor) {
        if (dato == null || valor == null || valor.isNull()) {
            return dato == null && (valor == null || valor.isNull());
        }
        if (valor.isBoolean()) {
            return dato instanceof Boolean b && b == valor.asBoolean();
        }
        if (valor.isNumber()) {
            BigDecimal numero = aNumero(dato);
            return numero != null && numero.compareTo(valor.decimalValue()) == 0;
        }
        return !(dato instanceof List<?>) && String.valueOf(dato).equals(valor.asText());
    }

    private static boolean perteneceA(Object dato, JsonNode valores) {
        if (valores == null || !valores.isArray()) {
            return invalida(valores);
        }
        for (JsonNode v : valores) {
            if (igual(dato, v)) {
                return true;
            }
        }
        return false;
    }

    private static boolean contiene(Object dato, JsonNode valor) {
        if (!(dato instanceof List<?> lista) || valor == null) {
            return false;
        }
        return lista.stream().anyMatch(e -> igual(e, valor));
    }

    /** Compara numeros o fechas ISO; {@code signo} 1 = mayor, -1 = menor; {@code inclusivo} acepta la igualdad. */
    private static boolean comparar(Object dato, JsonNode valor, int signo, boolean inclusivo) {
        if (dato == null || valor == null || valor.isNull()) {
            return false;
        }
        int resultado;
        BigDecimal a = aNumero(dato);
        if (a != null && valor.isNumber()) {
            resultado = a.compareTo(valor.decimalValue());
        } else if (dato instanceof CharSequence && valor.isTextual()) {
            resultado = dato.toString().compareTo(valor.asText());
        } else {
            return false;
        }
        return resultado == 0 ? inclusivo : Integer.signum(resultado) == signo;
    }

    private static BigDecimal aNumero(Object dato) {
        if (dato instanceof BigDecimal b) {
            return b;
        }
        if (dato instanceof Number n) {
            return new BigDecimal(n.toString());
        }
        if (dato instanceof CharSequence texto) {
            try {
                return new BigDecimal(texto.toString().trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static boolean invalida(JsonNode condicion) {
        LOG.warn("Condicion de catalogo mal formada; se evalua como falsa: {}", condicion);
        return false;
    }
}
