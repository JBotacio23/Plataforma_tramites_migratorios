package pa.tramites.portal.documentos.app;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.apache.tika.detect.DefaultDetector;
import org.apache.tika.detect.Detector;
import org.apache.tika.metadata.Metadata;
import org.springframework.stereotype.Component;

/** Detecta el tipo REAL del archivo por su contenido (bytes magicos, Apache Tika), ignorando nombre y cabeceras. */
@Component
public class DetectorContenido {

    private final Detector detector = new DefaultDetector();

    /** Tipo MIME base detectado (p. ej. {@code application/pdf}); {@code application/octet-stream} si no se reconoce. */
    public String detectar(byte[] contenido) {
        try (InputStream in = new ByteArrayInputStream(contenido)) {
            return detector.detect(in, new Metadata()).getBaseType().toString();
        } catch (IOException e) {
            return "application/octet-stream";
        }
    }
}
