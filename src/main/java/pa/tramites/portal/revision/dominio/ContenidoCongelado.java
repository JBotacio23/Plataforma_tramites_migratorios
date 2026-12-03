package pa.tramites.portal.revision.dominio;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Huella del contenido que se remite (HU-092): SHA-256 de los datos canonicos (claves ordenadas) + la huella de cada
 * archivo adjunto + el resultado de cada comprobacion. Al remitir queda guardada y el trigger de BD impide cambiar los
 * datos de una version que no es borrador; la aprobacion cita esta misma huella como evidencia (HU-099).
 */
public final class ContenidoCongelado {

    private ContenidoCongelado() { }

    public static byte[] hash(String datosCanonicos, List<String> adjuntos, List<String> comprobaciones) {
        StringBuilder sb = new StringBuilder("datos:").append(datosCanonicos);
        adjuntos.stream().sorted().forEach(a -> sb.append("\nadjunto:").append(a));
        comprobaciones.stream().sorted().forEach(c -> sb.append("\ncomprobacion:").append(c));
        try {
            return MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String hex(byte[] hash) {
        return hash == null ? null : HexFormat.of().formatHex(hash);
    }
}
