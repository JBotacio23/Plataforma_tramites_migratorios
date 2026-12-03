package pa.tramites.portal.auth.dominio;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.OptionalLong;
import javax.crypto.spec.SecretKeySpec;

/** TOTP (RFC 6238): SHA-1, 6 digitos, paso de 30 s y tolerancia de un paso. Puro: sin BD ni Spring. */
public final class Totp {

    public static final int PASO_SEGUNDOS = 30;
    private static final int TOLERANCIA_PASOS = 1;
    private static final int BYTES_SECRETO = 20;
    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom RNG = new SecureRandom();
    private static final TimeBasedOneTimePasswordGenerator GENERADOR = new TimeBasedOneTimePasswordGenerator();

    private Totp() { }

    /** Secreto nuevo de 160 bits en base32 sin relleno (formato de las apps autenticadoras). */
    public static String secretoNuevo() {
        byte[] b = new byte[BYTES_SECRETO];
        RNG.nextBytes(b);
        return aBase32(b);
    }

    /** Codigo de 6 digitos valido en el instante dado. */
    public static String codigo(String secretoBase32, Instant instante) {
        try {
            return GENERADOR.generateOneTimePasswordString(
                    new SecretKeySpec(deBase32(secretoBase32), GENERADOR.getAlgorithm()), instante);
        } catch (InvalidKeyException e) {
            throw new IllegalStateException("Secreto TOTP no válido", e);
        }
    }

    /** Paso de tiempo al que corresponde {@code codigo}, si es valido ahora (+-1 paso); vacio si no. */
    public static OptionalLong pasoValido(String secretoBase32, String codigo, Instant ahora) {
        if (codigo == null || !codigo.matches("\\d{6}")) {
            return OptionalLong.empty();
        }
        long actual = ahora.getEpochSecond() / PASO_SEGUNDOS;
        OptionalLong encontrado = OptionalLong.empty();
        for (long paso = actual - TOLERANCIA_PASOS; paso <= actual + TOLERANCIA_PASOS; paso++) {
            String esperado = codigo(secretoBase32, Instant.ofEpochSecond(paso * PASO_SEGUNDOS));
            // Comparacion en tiempo constante y sin salir antes del bucle.
            if (MessageDigest.isEqual(esperado.getBytes(StandardCharsets.US_ASCII),
                    codigo.getBytes(StandardCharsets.US_ASCII))) {
                encontrado = OptionalLong.of(paso);
            }
        }
        return encontrado;
    }

    /** URI {@code otpauth://} que codifica el QR de enrolamiento. */
    public static String uri(String emisor, String cuenta, String secretoBase32) {
        String e = codificar(emisor);
        return "otpauth://totp/" + e + ":" + codificar(cuenta) + "?secret=" + secretoBase32 + "&issuer=" + e
                + "&algorithm=SHA1&digits=6&period=" + PASO_SEGUNDOS;
    }

    private static String codificar(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    static String aBase32(byte[] datos) {
        StringBuilder s = new StringBuilder();
        int buffer = 0;
        int bits = 0;
        for (byte b : datos) {
            buffer = (buffer << 8) | (b & 0xff);
            bits += 8;
            while (bits >= 5) {
                s.append(BASE32.charAt((buffer >> (bits - 5)) & 31));
                bits -= 5;
            }
        }
        if (bits > 0) {
            s.append(BASE32.charAt((buffer << (5 - bits)) & 31));
        }
        return s.toString();
    }

    static byte[] deBase32(String texto) {
        byte[] salida = new byte[texto.length() * 5 / 8];
        int buffer = 0;
        int bits = 0;
        int i = 0;
        for (char c : texto.toCharArray()) {
            int v = BASE32.indexOf(c);
            if (v < 0) {
                throw new IllegalArgumentException("Base32 no válido");
            }
            buffer = (buffer << 5) | v;
            bits += 5;
            if (bits >= 8) {
                salida[i++] = (byte) (buffer >> (bits - 8));
                bits -= 8;
            }
        }
        return salida;
    }
}
