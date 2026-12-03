package pa.tramites.portal.formularios.dominio;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Campo;

/**
 * Normaliza y valida UN valor segun el tipo del campo del catalogo (HU-052 fechas, HU-053 numeros). Devuelve el valor
 * normalizado (texto, Long/BigDecimal, fecha ISO, Boolean, lista) o un {@link Rechazo} con el mensaje para el usuario.
 * No guarda nada: el motor decide que hacer con los rechazos.
 */
final class ValidadorValor {

    /** Valor rechazado con su mensaje (en espanol, apto para mostrar junto al campo). */
    record Rechazo(String mensaje) { }

    private static final DateTimeFormatter ISO =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n\\r\\t]]");
    private static final Pattern LINEA = Pattern.compile("\\p{Cntrl}");
    private static final Pattern TELEFONO = Pattern.compile("^\\+?[0-9][0-9 ()\\-.]{4,28}[0-9]$");
    private static final Pattern CORREO = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$");
    private static final Pattern ENTERO_O_DECIMAL = Pattern.compile("-?\\d{1,40}(\\.\\d{1,20})?");
    private static final int MAX_TEXTO = 300;
    private static final int MAX_TEXTO_LARGO = 4000;
    private static final int MAX_DIGITOS = 15;
    private static final int MAX_OPCIONES = 50;
    private static final int ANIO_MIN = 1900;
    private static final int ANIO_MAX = 2100;
    private static final int MAX_CORREO = 254;

    private ValidadorValor() { }

    static Object normalizar(Campo c, Object bruto, LocalDate hoy, Set<String> paises) {
        return switch (c.tipo()) {
            case TEXTO -> texto(bruto, MAX_TEXTO, true);
            case TEXTO_LARGO -> texto(bruto, MAX_TEXTO_LARGO, false);
            case NUMERO -> numero(c, bruto, false);
            case MONEDA -> numero(c, bruto, true);
            case FECHA -> fecha(c, bruto, hoy);
            case SELECCION -> seleccion(c, bruto);
            case MULTISELECCION -> multiseleccion(c, bruto);
            case BOOLEANO -> booleano(bruto);
            case PAIS -> pais(bruto, paises);
            case TELEFONO -> telefono(bruto);
            case EMAIL -> correo(bruto);
        };
    }

    private static Object texto(Object bruto, int maximo, boolean unaLinea) {
        if (!(bruto instanceof CharSequence cs)) {
            return new Rechazo("Debe ser un texto");
        }
        String t = cs.toString().trim();
        if (t.length() > maximo) {
            return new Rechazo("Demasiado largo (máximo " + maximo + " caracteres)");
        }
        if ((unaLinea ? LINEA : CONTROL).matcher(t).find()) {
            return new Rechazo("Contiene caracteres no válidos");
        }
        return t;
    }

    private static Object numero(Campo c, Object bruto, boolean moneda) {
        BigDecimal n = aNumero(bruto);
        if (n == null) {
            return new Rechazo(moneda ? "Debe ser un importe numérico" : "Debe ser un número");
        }
        if (n.precision() - n.scale() > MAX_DIGITOS) {
            return new Rechazo("El número es demasiado grande");
        }
        if (moneda && n.signum() < 0) {
            return new Rechazo("El importe no puede ser negativo");
        }
        if (moneda && n.stripTrailingZeros().scale() > 2) {
            return new Rechazo("Use como máximo dos decimales");
        }
        if (c.minNum() != null && n.compareTo(c.minNum()) < 0) {
            return new Rechazo("Debe ser mayor o igual a " + plano(c.minNum()));
        }
        if (c.maxNum() != null && n.compareTo(c.maxNum()) > 0) {
            return new Rechazo("Debe ser menor o igual a " + plano(c.maxNum()));
        }
        return compacto(n);
    }

    private static BigDecimal aNumero(Object bruto) {
        if (bruto instanceof Number n) {
            return aDecimal(n.toString());
        }
        if (bruto instanceof CharSequence cs) {
            String t = cs.toString().trim();
            return ENTERO_O_DECIMAL.matcher(t).matches() ? aDecimal(t) : null;
        }
        return null;
    }

    private static BigDecimal aDecimal(String texto) {
        try {
            return new BigDecimal(texto);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String plano(BigDecimal n) {
        return n.stripTrailingZeros().toPlainString();
    }

    /** Entero como Long y decimal como BigDecimal en notacion plana (JSON estable). */
    private static Object compacto(BigDecimal n) {
        BigDecimal limpio = n.stripTrailingZeros();
        if (limpio.scale() <= 0) {
            try {
                return limpio.longValueExact();
            } catch (ArithmeticException e) {
                return limpio.setScale(0);
            }
        }
        return limpio;
    }

    private static Object fecha(Campo c, Object bruto, LocalDate hoy) {
        if (!(bruto instanceof CharSequence cs)) {
            return new Rechazo("Use el formato AAAA-MM-DD");
        }
        LocalDate fecha;
        try {
            fecha = LocalDate.parse(cs.toString().trim(), ISO);
        } catch (DateTimeException e) {
            return new Rechazo("Fecha no válida (use el formato AAAA-MM-DD)");
        }
        if (fecha.getYear() < ANIO_MIN || fecha.getYear() > ANIO_MAX) {
            return new Rechazo("El año debe estar entre " + ANIO_MIN + " y " + ANIO_MAX);
        }
        String problema = reglaFecha(c, fecha, hoy);
        return problema == null ? fecha.toString() : new Rechazo(problema);
    }

    private static String reglaFecha(Campo c, LocalDate fecha, LocalDate hoy) {
        // Sin "hoy" (relectura de valores ya guardados) no se reaplican las reglas relativas a la fecha actual.
        if (c.reglaFecha() == null || hoy == null) {
            return null;
        }
        return switch (c.reglaFecha()) {
            case NO_FUTURA -> fecha.isAfter(hoy) ? "La fecha no puede ser futura" : null;
            case FUTURA -> fecha.isAfter(hoy) ? null : "La fecha debe ser posterior a hoy";
            case HOY_O_FUTURA -> fecha.isBefore(hoy) ? "La fecha debe ser hoy o posterior" : null;
            case NO_ANTERIOR_A_CAMPO -> null; // depende de otro campo: la comprueba el motor
        };
    }

    private static Object seleccion(Campo c, Object bruto) {
        if (!(bruto instanceof CharSequence cs)) {
            return new Rechazo("Seleccione una opción");
        }
        String valor = cs.toString().trim();
        Set<String> validas = opciones(c.opciones());
        if (!validas.isEmpty() && !validas.contains(valor)) {
            return new Rechazo("Seleccione una opción válida");
        }
        return valor.length() > MAX_TEXTO ? new Rechazo("Opción no válida") : valor;
    }

    private static Object multiseleccion(Campo c, Object bruto) {
        if (!(bruto instanceof List<?> lista) || lista.size() > MAX_OPCIONES) {
            return new Rechazo("Seleccione una o más opciones");
        }
        Set<String> validas = opciones(c.opciones());
        Set<String> elegidas = new LinkedHashSet<>();
        for (Object o : lista) {
            if (!(o instanceof CharSequence cs) || (!validas.isEmpty() && !validas.contains(cs.toString().trim()))) {
                return new Rechazo("Hay una opción no válida");
            }
            elegidas.add(cs.toString().trim());
        }
        return new ArrayList<>(elegidas);
    }

    private static Set<String> opciones(JsonNode opciones) {
        Set<String> valores = new LinkedHashSet<>();
        if (opciones != null && opciones.isArray()) {
            for (JsonNode o : opciones) {
                valores.add(o.path("valor").asText());
            }
        }
        return valores;
    }

    private static Object booleano(Object bruto) {
        if (bruto instanceof Boolean b) {
            return b;
        }
        if (bruto instanceof CharSequence cs) {
            String t = cs.toString().trim().toLowerCase(Locale.ROOT);
            if ("true".equals(t) || "false".equals(t)) {
                return Boolean.valueOf(t);
            }
        }
        return new Rechazo("Debe ser verdadero o falso");
    }

    private static Object pais(Object bruto, Set<String> paises) {
        if (bruto instanceof CharSequence cs && paises.contains(cs.toString().trim().toUpperCase(Locale.ROOT))) {
            return cs.toString().trim().toUpperCase(Locale.ROOT);
        }
        return new Rechazo("País no válido (use el código de tres letras del catálogo)");
    }

    private static Object telefono(Object bruto) {
        if (bruto instanceof CharSequence cs && TELEFONO.matcher(cs.toString().trim()).matches()) {
            return cs.toString().trim();
        }
        return new Rechazo("Teléfono no válido");
    }

    private static Object correo(Object bruto) {
        if (bruto instanceof CharSequence cs && cs.length() <= MAX_CORREO
                && CORREO.matcher(cs.toString().trim()).matches()) {
            return cs.toString().trim();
        }
        return new Rechazo("Correo electrónico no válido");
    }
}
