package pa.tramites.portal.comun;

import com.fasterxml.jackson.core.JsonStreamContext;
import java.util.regex.Pattern;
import net.logstash.logback.mask.ValueMasker;

/**
 * Enmascara datos sensibles en los logs JSON (correos, credenciales, tokens, pasaportes, RUEX).
 * Se registra en logback-spring.xml como {@code valueMasker} del generador JSON.
 */
public class MascaraDatos implements ValueMasker {

    private static final Pattern CORREO =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern CREDENCIAL = Pattern.compile(
            "(?i)(password|clave[a-zA-Z]*|contrase[a-z]*|secret|secreto|token|api[_-]?key|authorization)(\"?\\s*[:=]\\s*\"?)[^\\s\",;]+");
    private static final Pattern RUTA_TOKEN = Pattern.compile("(/invitaciones/)[A-Za-z0-9_~-]{20,}");
    private static final Pattern BEARER = Pattern.compile("(?i)Bearer\\s+[A-Za-z0-9._~+/-]+=*");
    private static final Pattern DOCUMENTO = Pattern.compile(
            "(?i)(pasaporte|passport|ruex)(\\W{0,3})[A-Z0-9-]{5,}");

    @Override
    public Object mask(JsonStreamContext context, Object value) {
        return value instanceof CharSequence texto ? enmascarar(texto.toString()) : null;
    }

    /** Devuelve el texto con los datos sensibles reemplazados; no modifica el original. */
    public static String enmascarar(String texto) {
        if (texto == null || texto.isEmpty()) {
            return texto;
        }
        String r = CORREO.matcher(texto).replaceAll("[correo]");
        r = RUTA_TOKEN.matcher(r).replaceAll("$1***");
        r = BEARER.matcher(r).replaceAll("Bearer ***");
        r = CREDENCIAL.matcher(r).replaceAll("$1$2***");
        return DOCUMENTO.matcher(r).replaceAll("$1$2***");
    }
}
