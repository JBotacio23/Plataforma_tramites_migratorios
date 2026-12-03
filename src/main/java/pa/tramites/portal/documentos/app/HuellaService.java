package pa.tramites.portal.documentos.app;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/**
 * Huella SHA-256 calculada SIEMPRE en el servidor sobre el contenido recibido (HU-065); cualquier huella que declare el
 * cliente se ignora. La huella no es un repositorio publico: solo identifica el archivo dentro de su propio cliente.
 */
@Component
public class HuellaService {

    /** SHA-256 (32 bytes) del contenido. */
    public byte[] sha256(byte[] contenido) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(contenido);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }

    /** SHA-256 en hexadecimal minusculas (igual que {@code sha256sum}). */
    public String sha256Hex(byte[] contenido) {
        return HexFormat.of().formatHex(sha256(contenido));
    }
}
