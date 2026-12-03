package pa.tramites.portal.verificaciones.dominio;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Contrato MINIMO de una verificacion (HU-072, Ley 81): solo los campos {@code parametros_campos} del requisito se
 * transmiten a la entidad; el resto del expediente jamas sale. El hash de los parametros permite detectar que cambiaron
 * (D07) sin guardar los valores en la consulta.
 */
public final class ContratoMinimo {

    private ContratoMinimo() { }

    /** Valor de texto normalizado de un dato del formulario ({@code null} si esta vacio). */
    public static String normalizar(Object valor) {
        if (valor == null) {
            return null;
        }
        String texto = valor instanceof BigDecimal b ? b.stripTrailingZeros().toPlainString() : String.valueOf(valor);
        texto = texto.trim();
        return texto.isEmpty() ? null : texto;
    }

    /** Parametros a transmitir, en el orden del contrato; omite los campos sin valor. */
    public static Map<String, String> parametros(List<String> campos, Map<String, Object> datos) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String campo : campos) {
            String v = normalizar(datos.get(campo));
            if (v != null) {
                m.put(campo, v);
            }
        }
        return m;
    }

    /** Campos exigidos por el contrato que todavia no tienen valor. */
    public static List<String> faltantes(List<String> campos, Map<String, Object> datos) {
        List<String> falta = new ArrayList<>();
        for (String campo : campos) {
            if (normalizar(datos.get(campo)) == null) {
                falta.add(campo);
            }
        }
        return falta;
    }

    /** SHA-256 estable de entidad + tipo + pares clave=valor (en el orden del contrato). */
    public static byte[] hash(String entidad, String verificacionTipo, Map<String, String> parametros) {
        StringBuilder sb = new StringBuilder(entidad).append('|').append(verificacionTipo);
        parametros.forEach((k, v) -> sb.append('|').append(k).append('=').append(v));
        try {
            return MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
