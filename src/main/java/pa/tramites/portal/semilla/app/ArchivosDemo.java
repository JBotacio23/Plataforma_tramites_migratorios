package pa.tramites.portal.semilla.app;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import pa.tramites.portal.documentos.infra.AnalizadorHeuristico;

/**
 * Archivos SINTETICOS de la semilla de demostracion (perfiles demo/qa): PDF e imagenes diminutos generados en memoria
 * con el texto "DOCUMENTO DE DEMOSTRACIÓN". No contienen datos reales. Los PDF con contenido activo o con la firma de
 * prueba EICAR existen para mostrar la cuarentena y el rechazo; la firma se ensambla en ejecucion (inofensiva).
 */
final class ArchivosDemo {

    private static final String TEXTO = "DOCUMENTO DE DEMOSTRACIÓN";

    private ArchivosDemo() { }

    /** PDF de una pagina con el texto de demostracion y una etiqueta (p. ej. el tipo de documento). */
    static byte[] pdf(String etiqueta) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A6, 24, 24, 24, 24);
        try {
            PdfWriter.getInstance(doc, out);
            doc.open();
            doc.add(new Paragraph(TEXTO, new Font(Font.HELVETICA, 12, Font.BOLD)));
            doc.add(new Paragraph(etiqueta, new Font(Font.HELVETICA, 10)));
            doc.add(new Paragraph("Archivo ficticio generado por la semilla. Sin valor legal.", new Font(Font.HELVETICA, 8)));
        } catch (DocumentException e) {
            throw new IllegalStateException("No se pudo generar el PDF de demostracion", e);
        } finally {
            doc.close();
        }
        return out.toByteArray();
    }

    /** PNG de 96x64 con formas de colores (sin texto, para no depender de fuentes del sistema). */
    static byte[] png(int tono) {
        BufferedImage imagen = new BufferedImage(96, 64, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = imagen.createGraphics();
        try {
            g.setColor(new Color(240, 238, 230));
            g.fillRect(0, 0, 96, 64);
            g.setColor(new Color(40 + tono % 160, 90, 140));
            g.fillRect(8, 8, 80, 12);
            g.setColor(new Color(150, 150 + tono % 100, 150));
            g.fillRect(8, 28, 52, 8);
            g.fillRect(8, 42, 36, 8);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(imagen, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    /** PDF con un marcador de JavaScript: el analizador heuristico lo deja en CUARENTENA (no concluyente). */
    static byte[] pdfConContenidoActivo(String etiqueta) {
        return anexar(pdf(etiqueta), "\n% demostracion de cuarentena\n1 0 obj << /Type /Action /S /JavaScript /JS (app.alert) >> endobj\n");
    }

    /** PDF con la firma de prueba EICAR: el analizador lo RECHAZA. */
    static byte[] pdfConFirmaDePrueba(String etiqueta) {
        byte[] base = pdf(etiqueta);
        byte[] firma = AnalizadorHeuristico.firmaDePrueba();
        byte[] resultado = new byte[base.length + firma.length + 2];
        System.arraycopy(base, 0, resultado, 0, base.length);
        resultado[base.length] = '\n';
        resultado[base.length + 1] = '%';
        System.arraycopy(firma, 0, resultado, base.length + 2, firma.length);
        return resultado;
    }

    private static byte[] anexar(byte[] base, String texto) {
        byte[] extra = texto.getBytes(StandardCharsets.ISO_8859_1);
        byte[] resultado = new byte[base.length + extra.length];
        System.arraycopy(base, 0, resultado, 0, base.length);
        System.arraycopy(extra, 0, resultado, base.length, extra.length);
        return resultado;
    }
}
