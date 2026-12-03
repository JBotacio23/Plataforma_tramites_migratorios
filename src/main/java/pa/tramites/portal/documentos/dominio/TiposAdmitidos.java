package pa.tramites.portal.documentos.dominio;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tipos de archivo que la plataforma sabe manejar (por CONTENIDO, no por extension): PDF, JPEG y PNG. La configuracion
 * ({@code DOC_ALLOWED_MIME}) solo puede restringir este conjunto, nunca ampliarlo.
 */
public final class TiposAdmitidos {

    /** Tipo MIME -> extensiones validas (minusculas). */
    private static final Map<String, List<String>> EXTENSIONES = Map.of(
            "application/pdf", List.of("pdf"),
            "image/jpeg", List.of("jpg", "jpeg"),
            "image/png", List.of("png"));

    private static final Map<String, String> ETIQUETAS = Map.of(
            "application/pdf", "PDF",
            "image/jpeg", "Imagen JPEG",
            "image/png", "Imagen PNG");

    private TiposAdmitidos() { }

    /** Tipos soportados por la plataforma. */
    public static Set<String> soportados() {
        return EXTENSIONES.keySet();
    }

    public static List<String> extensiones(String mime) {
        return EXTENSIONES.getOrDefault(mime, List.of());
    }

    public static String etiqueta(String mime) {
        return ETIQUETAS.getOrDefault(mime, mime);
    }
}
