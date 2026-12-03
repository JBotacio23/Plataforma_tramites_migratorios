package pa.tramites.portal.documentos.app;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.config.AppProperties;
import pa.tramites.portal.documentos.dominio.ArchivoEntrante;
import pa.tramites.portal.documentos.dominio.TiposAdmitidos;

/**
 * Valida un archivo ANTES de tocar la base de datos (HU-059, 060): no vacio, dentro del limite, con extension admitida
 * y con contenido REAL (Tika) coherente con la extension. Si algo falla, no se guarda nada (el borrador no cambia).
 */
@Component
public class ValidadorArchivo {

    private static final int MAX_NOMBRE = 150;
    private static final String CAMPO = "archivo";

    /** Archivo aceptado: nombre saneado y tipo detectado por contenido. */
    public record Valido(String nombre, String mime) { }

    private final AppProperties.Documentos config;
    private final DetectorContenido detector;
    private final InspectorPdf inspectorPdf;

    public ValidadorArchivo(AppProperties props, DetectorContenido detector, InspectorPdf inspectorPdf) {
        this.config = props.documentos();
        this.detector = detector;
        this.inspectorPdf = inspectorPdf;
    }

    public long maxBytes() {
        return config.maxBytes();
    }

    /** Tipos MIME admitidos: la configuracion restringida a los que la plataforma sabe manejar. */
    public List<String> mimesPermitidos() {
        Set<String> soportados = TiposAdmitidos.soportados();
        return config.mimePermitidos().stream().map(String::trim).filter(soportados::contains).distinct().toList();
    }

    public Valido validar(ArchivoEntrante archivo) {
        return validar(archivo, null);
    }

    /**
     * Igual que {@link #validar(ArchivoEntrante)} y, si es PDF, revisa su contenido con el limite de paginas del tipo
     * de documento ({@code tipoDocumento} = codigo de catalogo; {@code null} usa el limite general).
     */
    public Valido validar(ArchivoEntrante archivo, String tipoDocumento) {
        if (archivo == null || archivo.tamano() == 0) {
            throw ApiException.invalido("ARCHIVO_VACIO", "El archivo está vacío.",
                    List.of(new ApiException.Campo(CAMPO, "Archivo vacío")));
        }
        if (archivo.tamano() > config.maxBytes()) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "ARCHIVO_DEMASIADO_GRANDE",
                    "El archivo supera el tamaño máximo de " + (config.maxBytes() / (1024 * 1024)) + " MB.")
                    .con("maxBytes", config.maxBytes());
        }
        String nombre = sanear(archivo.nombre());
        String extension = extension(nombre);
        List<String> mimes = mimesPermitidos();
        Set<String> extensionesAdmitidas = mimes.stream().flatMap(m -> TiposAdmitidos.extensiones(m).stream())
                .collect(Collectors.toSet());
        if (!extensionesAdmitidas.contains(extension)) {
            throw ApiException.invalido("TIPO_NO_ADMITIDO",
                    "Solo se admiten archivos " + etiquetas(mimes) + ".",
                    List.of(new ApiException.Campo(CAMPO, "Extensión no admitida")));
        }
        String mime = detector.detectar(archivo.contenido());
        if (!mimes.contains(mime) || !TiposAdmitidos.extensiones(mime).contains(extension)) {
            throw ApiException.invalido("EXTENSION_ENGANOSA",
                    "El contenido real del archivo no coincide con su extensión; se rechazó.",
                    List.of(new ApiException.Campo(CAMPO, "Contenido distinto de la extensión")));
        }
        if (InspectorPdf.MIME.equals(mime)) {
            inspectorPdf.inspeccionar(archivo.contenido(), config.maxPaginasPdf(tipoDocumento));
        }
        return new Valido(nombre, mime);
    }

    private static String etiquetas(List<String> mimes) {
        return mimes.stream().map(TiposAdmitidos::etiqueta).collect(Collectors.joining(", "));
    }

    /** Nombre sin rutas ni caracteres de control o reservados (nunca se usa para escribir en disco). */
    static String sanear(String original) {
        String base = original == null ? "" : original.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1);
        base = base.replaceAll("[\\p{Cntrl}<>:\"|?*]", "_").trim();
        if (base.length() > MAX_NOMBRE) {
            String ext = extension(base);
            base = base.substring(0, MAX_NOMBRE - ext.length() - 1) + "." + ext;
        }
        return base.isEmpty() ? "archivo" : base;
    }

    static String extension(String nombre) {
        int punto = nombre.lastIndexOf('.');
        return punto < 0 || punto == nombre.length() - 1 ? "" : nombre.substring(punto + 1).toLowerCase(Locale.ROOT);
    }
}
