package pa.tramites.portal.testsupport;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import pa.tramites.portal.documentos.infra.AnalizadorHeuristico;

/** Archivos sinteticos de prueba (nada real). Cada llamada produce contenido DISTINTO para evitar falsos duplicados. */
public final class Archivos {

    private static final AtomicInteger SECUENCIA = new AtomicInteger();

    private Archivos() { }

    /** PDF valido de una pagina con un texto unico (pasa la validacion de contenido de PDF). */
    public static byte[] pdf() {
        return pdf("prueba " + SECUENCIA.incrementAndGet());
    }

    public static byte[] pdf(String texto) {
        return pdfConPaginas(1, texto);
    }

    /** PDF con {@code paginas} paginas, cada una con texto. */
    public static byte[] pdfConPaginas(int paginas, String texto) {
        try (PDDocument doc = new PDDocument()) {
            PDType1Font fuente = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int i = 1; i <= paginas; i++) {
                PDPage pagina = new PDPage();
                doc.addPage(pagina);
                try (PDPageContentStream cs = new PDPageContentStream(doc, pagina)) {
                    cs.beginText();
                    cs.setFont(fuente, 12);
                    cs.newLineAtOffset(72, 720);
                    cs.showText(texto + " - pagina " + i);
                    cs.endText();
                }
            }
            return guardar(doc);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** PDF con {@code paginas} paginas en blanco (sin texto ni dibujo). */
    public static byte[] pdfEnBlanco(int paginas) {
        try (PDDocument doc = new PDDocument()) {
            for (int i = 0; i < paginas; i++) {
                doc.addPage(new PDPage());
            }
            doc.getDocumentInformation().setTitle("blanco " + SECUENCIA.incrementAndGet());
            return guardar(doc);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** PDF "escaneado": una pagina sin texto con un rectangulo oscuro dibujado (contenido solo visual). */
    public static byte[] pdfSoloImagen() {
        try (PDDocument doc = new PDDocument()) {
            PDPage pagina = new PDPage();
            doc.addPage(pagina);
            try (PDPageContentStream cs = new PDPageContentStream(doc, pagina)) {
                cs.setNonStrokingColor(0.1f, 0.1f, 0.1f);
                cs.addRect(100, 300, 400, 300);
                cs.fill();
            }
            doc.getDocumentInformation().setTitle("escaneo " + SECUENCIA.incrementAndGet());
            return guardar(doc);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] guardar(PDDocument doc) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out);
        return out.toByteArray();
    }

    public static byte[] png() {
        return imagen("png");
    }

    public static byte[] jpeg() {
        return imagen("jpg");
    }

    private static byte[] imagen(String formato) {
        int n = SECUENCIA.incrementAndGet();
        BufferedImage img = new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(new Color(n % 256, (n * 7) % 256, (n * 13) % 256));
            g.fillRect(0, 0, 40, 30);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(img, formato, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    /** PDF con la firma de prueba EICAR anexa: debe ser RECHAZADO por el analizador. */
    public static byte[] pdfConEicar() {
        return concatenar(pdf(), "\n%".getBytes(StandardCharsets.ISO_8859_1), AnalizadorHeuristico.firmaDePrueba());
    }

    /** PDF con JavaScript: queda en CUARENTENA (no concluyente). */
    public static byte[] pdfConJavascript() {
        return concatenar(pdf(), "\n1 0 obj << /S /JavaScript /JS (app.alert) >> endobj\n".getBytes(StandardCharsets.ISO_8859_1));
    }

    /** PDF con accion de lanzamiento de programas: RECHAZADO. */
    public static byte[] pdfConLaunch() {
        return concatenar(pdf(), "\n1 0 obj << /S /Launch /F (cmd) >> endobj\n".getBytes(StandardCharsets.ISO_8859_1));
    }

    /** Ejecutable de Windows (cabecera MZ) para probar la extension enganosa. */
    public static byte[] ejecutable() {
        byte[] cuerpo = "This program cannot be run in DOS mode.".getBytes(StandardCharsets.ISO_8859_1);
        return concatenar(new byte[] {'M', 'Z', (byte) 0x90, 0}, cuerpo);
    }

    public static byte[] concatenar(byte[]... partes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : partes) {
            out.writeBytes(p);
        }
        return out.toByteArray();
    }

    public static byte[] grande(int bytes) {
        byte[] base = pdf();
        byte[] resultado = new byte[bytes];
        System.arraycopy(base, 0, resultado, 0, base.length);
        return resultado;
    }

    public static String sha256Hex(byte[] contenido) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenido));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
