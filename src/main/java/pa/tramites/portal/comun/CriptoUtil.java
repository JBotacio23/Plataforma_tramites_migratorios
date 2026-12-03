package pa.tramites.portal.comun;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Utilidades criptograficas puras: tokens aleatorios, SHA-256, HMAC-SHA-256 y claves aleatorias. */
public final class CriptoUtil {

    private static final SecureRandom RNG = new SecureRandom();
    /** Sin caracteres ambiguos (0/O, 1/l/I). */
    private static final String ALFABETO = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final String SIMBOLOS = "!#$%*+-=?@^_";

    private CriptoUtil() { }

    /** Token de 256 bits en base64url sin relleno. */
    public static String tokenAleatorio() {
        byte[] b = new byte[32];
        RNG.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    public static byte[] sha256(String texto) {
        return sha256(texto.getBytes(StandardCharsets.UTF_8));
    }

    public static byte[] sha256(byte[] datos) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(datos);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }

    public static byte[] hmacSha256(byte[] clave, String texto) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(clave, "HmacSHA256"));
            return mac.doFinal(texto.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA-256 no disponible", e);
        }
    }

    public static String hex(byte[] datos) {
        return HexFormat.of().formatHex(datos);
    }

    /** Clave aleatoria de {@code longitud} caracteres con al menos una mayuscula, minuscula, digito y simbolo. */
    public static String claveAleatoria(int longitud) {
        if (longitud < 8) {
            throw new IllegalArgumentException("longitud minima 8");
        }
        char[] c = new char[longitud];
        for (int i = 0; i < longitud; i++) {
            c[i] = ALFABETO.charAt(RNG.nextInt(ALFABETO.length()));
        }
        c[0] = "ABCDEFGHJKLMNPQRSTUVWXYZ".charAt(RNG.nextInt(24));
        c[1] = "abcdefghijkmnopqrstuvwxyz".charAt(RNG.nextInt(25));
        c[2] = "23456789".charAt(RNG.nextInt(8));
        c[3] = SIMBOLOS.charAt(RNG.nextInt(SIMBOLOS.length()));
        for (int i = longitud - 1; i > 0; i--) { // mezcla Fisher-Yates
            int j = RNG.nextInt(i + 1);
            char t = c[i];
            c[i] = c[j];
            c[j] = t;
        }
        return new String(c);
    }
}
