package pa.tramites.portal.documentos.app;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;
import pa.tramites.portal.comun.ApiException;

/**
 * Reglas de contenido de un PDF subido (antes de guardar nada):
 * <ul>
 *   <li>Se puede abrir: no esta danado ni protegido con contrasena ({@code PDF_ILEGIBLE}, {@code PDF_PROTEGIDO}).</li>
 *   <li>Tiene al menos una pagina ({@code PDF_SIN_PAGINAS}).</li>
 *   <li>No supera el maximo de paginas del tipo de documento: un archivo por documento solicitado, sin juntar varios
 *       documentos en un mismo PDF ({@code PDF_DEMASIADAS_PAGINAS}).</li>
 *   <li>No esta en blanco: alguna pagina tiene texto o algo visible al renderizarla ({@code PDF_VACIO}). Un escaneo
 *       sin texto pero con imagen pasa; una pagina blanca escaneada no.</li>
 * </ul>
 */
@Component
public class InspectorPdf {

    public static final String MIME = "application/pdf";
    private static final String CAMPO = "archivo";
    /** Resolucion del render de comprobacion: basta para distinguir una pagina blanca y es barata. */
    private static final float DPI_COMPROBACION = 24f;
    /** Un pixel cuenta como "tinta" si se aleja del blanco mas que esto (0-255). */
    private static final int UMBRAL_TINTA = 40;
    /** Fraccion minima de pixeles con tinta para considerar que la pagina tiene contenido. */
    private static final double FRACCION_MINIMA = 0.002;

    /** Resumen del PDF aceptado. */
    public record Resultado(int paginas) { }

    public Resultado inspeccionar(byte[] contenido, int maxPaginas) {
        try (PDDocument pdf = Loader.loadPDF(contenido)) {
            int paginas = pdf.getNumberOfPages();
            if (paginas == 0) {
                throw invalido("PDF_SIN_PAGINAS", "El PDF no tiene páginas.");
            }
            if (paginas > maxPaginas) {
                throw invalido("PDF_DEMASIADAS_PAGINAS", "El PDF tiene " + paginas + " páginas y este documento admite "
                        + "como máximo " + maxPaginas + ". Suba un archivo por cada documento solicitado.")
                        .con("paginas", paginas).con("maxPaginas", maxPaginas);
            }
            if (enBlanco(pdf)) {
                throw invalido("PDF_VACIO", "El PDF está en blanco: ninguna página tiene contenido.");
            }
            return new Resultado(paginas);
        } catch (InvalidPasswordException e) {
            throw invalido("PDF_PROTEGIDO", "El PDF está protegido con contraseña; súbalo sin protección.");
        } catch (IOException e) {
            throw invalido("PDF_ILEGIBLE", "El PDF está dañado o no se puede leer.");
        }
    }

    /** True si NINGUNA pagina tiene texto ni pixeles visibles. Para en cuanto encuentra contenido. */
    static boolean enBlanco(PDDocument pdf) throws IOException {
        PDFTextStripper texto = new PDFTextStripper();
        PDFRenderer render = new PDFRenderer(pdf);
        for (int i = 0; i < pdf.getNumberOfPages(); i++) {
            texto.setStartPage(i + 1);
            texto.setEndPage(i + 1);
            if (!texto.getText(pdf).isBlank()) {
                return false;
            }
            if (paginaConTinta(render, i)) {
                return false;
            }
        }
        return true;
    }

    /** Si el render falla (entorno sin fuentes, PDF raro), se asume contenido: nunca se rechaza por un fallo propio. */
    private static boolean paginaConTinta(PDFRenderer render, int pagina) {
        try {
            return tieneTinta(render.renderImageWithDPI(pagina, DPI_COMPROBACION, ImageType.GRAY));
        } catch (IOException | RuntimeException | LinkageError e) {
            return true;
        }
    }

    private static boolean tieneTinta(BufferedImage img) {
        long total = (long) img.getWidth() * img.getHeight();
        long minimo = Math.max(1, Math.round(total * FRACCION_MINIMA));
        long tinta = 0;
        var raster = img.getRaster();
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if (255 - raster.getSample(x, y, 0) > UMBRAL_TINTA && ++tinta >= minimo) {
                    return true;
                }
            }
        }
        return false;
    }

    private static ApiException invalido(String codigo, String mensaje) {
        return ApiException.invalido(codigo, mensaje, List.of(new ApiException.Campo(CAMPO, mensaje)));
    }
}
