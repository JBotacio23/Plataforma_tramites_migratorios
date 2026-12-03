package pa.tramites.portal.documentos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.documentos.app.InspectorPdf;
import pa.tramites.portal.testsupport.Archivos;

/** Reglas de contenido de PDF: legible, con paginas, sin exceder el maximo del tipo y no en blanco. */
@Tag("HU-059")
class InspectorPdfTest {

    private final InspectorPdf inspector = new InspectorPdf();

    private static String codigo(Throwable t) {
        return ((ApiException) t).codigo();
    }

    @Test
    void pdfConTextoSeAcepta() {
        assertThat(inspector.inspeccionar(Archivos.pdfConPaginas(3, "Pasaporte"), 10).paginas()).isEqualTo(3);
    }

    @Test
    void escaneoSinTextoPeroConContenidoVisualSeAcepta() {
        assertThat(inspector.inspeccionar(Archivos.pdfSoloImagen(), 10).paginas()).isEqualTo(1);
    }

    @Test
    void pdfEnBlancoSeRechaza() {
        assertThatThrownBy(() -> inspector.inspeccionar(Archivos.pdfEnBlanco(2), 10))
                .satisfies(t -> assertThat(codigo(t)).isEqualTo("PDF_VACIO"));
    }

    @Test
    void masPaginasQueElMaximoDelTipoSeRechaza() {
        assertThatThrownBy(() -> inspector.inspeccionar(Archivos.pdfConPaginas(7, "Antecedentes"), 6))
                .satisfies(t -> assertThat(codigo(t)).isEqualTo("PDF_DEMASIADAS_PAGINAS"))
                .hasMessageContaining("7 páginas").hasMessageContaining("máximo 6");
    }

    @Test
    void pdfDanadoOSinPaginasSeRechaza() {
        assertThatThrownBy(() -> inspector.inspeccionar("%PDF-1.4\nbasura".getBytes(StandardCharsets.ISO_8859_1), 10))
                .satisfies(t -> assertThat(codigo(t)).isIn("PDF_ILEGIBLE", "PDF_SIN_PAGINAS"));
    }

    @Test
    void pdfProtegidoConContrasenaSeRechaza() throws IOException {
        byte[] protegido;
        try (PDDocument doc = Loader.loadPDF(Archivos.pdf("secreto"))) {
            doc.protect(new StandardProtectionPolicy("duena", "usuaria", new AccessPermission()));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            protegido = out.toByteArray();
        }
        assertThatThrownBy(() -> inspector.inspeccionar(protegido, 10))
                .satisfies(t -> assertThat(codigo(t)).isEqualTo("PDF_PROTEGIDO"));
    }
}
