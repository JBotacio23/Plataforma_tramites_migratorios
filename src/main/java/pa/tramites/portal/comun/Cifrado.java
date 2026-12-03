package pa.tramites.portal.comun;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import pa.tramites.portal.config.AppProperties;

/** Cifrado AES-256-GCM de textos cortos (enlaces salientes). Formato: IV(12) || texto cifrado + etiqueta. */
@Component
public class Cifrado {

    private static final int IV_BYTES = 12;
    private static final int ETIQUETA_BITS = 128;

    private final SecureRandom rng = new SecureRandom();
    private final SecretKeySpec clave;

    public Cifrado(AppProperties props) {
        this.clave = new SecretKeySpec(decodificar(props.cryptoKey()), "AES");
    }

    static byte[] decodificar(String base64) {
        if (base64 == null || base64.isBlank()) {
            throw new IllegalStateException("APP_CRYPTO_KEY no esta definida");
        }
        String normalizada = base64.trim().replace('-', '+').replace('_', '/');
        byte[] bytes = Base64.getDecoder().decode(normalizada + "=".repeat((4 - normalizada.length() % 4) % 4));
        if (bytes.length != 32) {
            throw new IllegalStateException("APP_CRYPTO_KEY debe ser de 32 bytes (AES-256)");
        }
        return bytes;
    }

    public byte[] cifrar(String texto) {
        try {
            byte[] iv = new byte[IV_BYTES];
            rng.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, clave, new GCMParameterSpec(ETIQUETA_BITS, iv));
            byte[] cifrado = cipher.doFinal(texto.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(iv.length + cifrado.length).put(iv).put(cifrado).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar", e);
        }
    }

    public String descifrar(byte[] datos) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, clave, new GCMParameterSpec(ETIQUETA_BITS, datos, 0, IV_BYTES));
            return new String(cipher.doFinal(datos, IV_BYTES, datos.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo descifrar", e);
        }
    }
}
