package pa.tramites.portal.documentos.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.config.AppProperties;
import pa.tramites.portal.documentos.app.AdjuntoRepositorio.ItemPaquete;
import pa.tramites.portal.expedientes.app.ExpedienteRepositorio;
import pa.tramites.portal.expedientes.app.PreparacionExpediente;
import pa.tramites.portal.expedientes.app.PreparacionExpediente.Contexto;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Detalle;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Requisito;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Paquete del expediente (DOC-10; HU-071): ZIP con los archivos DISPONIBLES de la version actual, un indice en PDF y en
 * JSON (version, cliente, huellas SHA-256, estado de las comprobaciones) y un LEEME. Lleva SIEMPRE el rotulo "no
 * enviado al SNM": exportar no es presentar. Los nombres de las entradas se generan en el servidor (sin nombres del
 * usuario), asi que no hay recorrido de rutas.
 */
@Service
@Transactional
public class PaqueteService {

    public static final String ROTULO = "PAQUETE INTERNO DE PREPARACIÓN — NO ENVIADO AL SNM";
    private static final String TEXTO_LEEME = ROTULO + "\n\nEste paquete reúne los archivos del expediente tal como están en la"
            + " plataforma. No constituye una presentación ante el Servicio Nacional de Migración.\n"
            + "La presentación solo se registra cuando el abogado responsable, con poder vigente, informa la actuación.\n";
    private static final int TAMANO_FUENTE = 9;

    /** Paquete generado: nombre sugerido y contenido ZIP. */
    public record Paquete(String nombre, byte[] contenido) { }

    private final PreparacionExpediente preparacion;
    private final ExpedienteRepositorio expedientes;
    private final AdjuntoRepositorio adjuntos;
    private final AlmacenDocumental almacen;
    private final AuditoriaService auditoria;
    private final ObjectMapper mapper;
    private final long maxBytes;

    public PaqueteService(PreparacionExpediente preparacion, ExpedienteRepositorio expedientes, AdjuntoRepositorio adjuntos,
                          AlmacenDocumental almacen, AuditoriaService auditoria, ObjectMapper mapper, AppProperties props) {
        this.preparacion = preparacion;
        this.expedientes = expedientes;
        this.adjuntos = adjuntos;
        this.almacen = almacen;
        this.auditoria = auditoria;
        this.mapper = mapper;
        this.maxBytes = props.documentos().maxPaqueteBytes();
    }

    public Paquete generar(UsuarioSesion u, UUID expedienteId) {
        Contexto ctx = preparacion.lectura(expedienteId);
        Detalle e = expedientes.detalle(ctx.bufeteId(), expedienteId).orElseThrow(ApiException::noEncontrado);
        List<ItemPaquete> items = adjuntos.paquete(ctx.bufeteId(), e.versionActual().id());
        long total = items.stream().mapToLong(ItemPaquete::tamanoBytes).sum();
        if (total > maxBytes) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "PAQUETE_DEMASIADO_GRANDE",
                    "Los archivos del expediente superan el tamaño máximo del paquete.");
        }
        List<Map<String, Object>> filas = new ArrayList<>();
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(salida)) {
            int orden = 1;
            for (ItemPaquete item : items) {
                String entrada = String.format(Locale.ROOT, "%02d_%s.%s", orden, item.requisitoCodigo().toLowerCase(Locale.ROOT),
                        extension(item.mime()));
                zip.putNextEntry(new ZipEntry("archivos/" + entrada));
                if (!almacen.leer(ctx.bufeteId(), item.documentoId(), zip)) {
                    throw ApiException.noEncontrado();
                }
                zip.closeEntry();
                filas.add(fila(orden, entrada, item));
                orden++;
            }
            Map<String, Object> indice = indice(e, filas);
            agregar(zip, "indice.json", json(indice));
            agregar(zip, "indice.pdf", pdf(e, filas));
            agregar(zip, "LEEME.txt", TEXTO_LEEME.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        auditoria.registrarDe(u, Acciones.PAQUETE_EXPORTADO, "EXPEDIENTE", expedienteId,
                Map.of("archivos", items.size(), "version", e.versionActual().numero()));
        return new Paquete("paquete-" + e.codigo() + ".zip", salida.toByteArray());
    }

    private static String extension(String mime) {
        return switch (mime) {
            case "application/pdf" -> "pdf";
            case "image/png" -> "png";
            default -> "jpg";
        };
    }

    private static Map<String, Object> fila(int orden, String entrada, ItemPaquete i) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("orden", orden);
        f.put("archivo", "archivos/" + entrada);
        f.put("requisito", i.requisitoCodigo());
        f.put("requisitoNombre", i.requisitoNombre());
        f.put("sha256", i.sha256());
        f.put("mime", i.mime());
        f.put("tamanoBytes", i.tamanoBytes());
        f.put("estado", i.estado());
        f.put("origen", i.origen());
        f.put("vencido", i.vencido());
        return f;
    }

    private static Map<String, Object> indice(Detalle e, List<Map<String, Object>> filas) {
        Map<String, Object> raiz = new LinkedHashMap<>();
        raiz.put("rotulo", ROTULO);
        raiz.put("enviadoAlSnm", false);
        raiz.put("generadoEn", OffsetDateTime.now().toString());
        Map<String, Object> exp = new LinkedHashMap<>();
        exp.put("codigo", e.codigo());
        exp.put("cliente", e.clienteNombre());
        exp.put("modalidad", e.modalidadNombre());
        exp.put("fase", e.fase().name());
        exp.put("seguimiento", e.seguimiento().name());
        exp.put("version", e.versionActual().numero());
        exp.put("estadoVersion", e.versionActual().estado().name());
        raiz.put("expediente", exp);
        raiz.put("archivos", filas);
        List<Map<String, Object>> comprobaciones = new ArrayList<>();
        for (Requisito r : e.requisitos()) {
            if ("VERIFICACION".equals(r.tipo())) {
                comprobaciones.add(Map.of("requisito", r.codigo(), "nombre", r.nombre(), "aplica", r.aplica(),
                        "estado", r.estado().name()));
            }
        }
        raiz.put("comprobaciones", comprobaciones);
        return raiz;
    }

    private byte[] json(Map<String, Object> indice) {
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(indice);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Indice del paquete no serializable", ex);
        }
    }

    private static void agregar(ZipOutputStream zip, String nombre, byte[] contenido) throws IOException {
        zip.putNextEntry(new ZipEntry(nombre));
        zip.write(contenido);
        zip.closeEntry();
    }

    /** Indice legible: rotulo, datos del caso y tabla de archivos con su huella. */
    private static byte[] pdf(Detalle e, List<Map<String, Object>> filas) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4.rotate(), 36, 36, 40, 40);
        try {
            PdfWriter.getInstance(doc, out);
            doc.open();
            doc.add(new Paragraph(ROTULO, new Font(Font.HELVETICA, 14, Font.BOLD)));
            doc.add(new Paragraph("Expediente " + e.codigo() + " · " + e.modalidadNombre() + " · versión "
                    + e.versionActual().numero() + " (" + e.versionActual().estado() + ")", new Font(Font.HELVETICA, 10)));
            doc.add(new Paragraph("Cliente: " + e.clienteNombre(), new Font(Font.HELVETICA, 10)));
            doc.add(new Paragraph(" "));
            PdfPTable tabla = new PdfPTable(new float[] {1f, 3f, 5f, 2f, 7f});
            tabla.setWidthPercentage(100);
            for (String titulo : List.of("N.º", "Requisito", "Archivo", "Origen", "SHA-256")) {
                PdfPCell celda = new PdfPCell(new Phrase(titulo, new Font(Font.HELVETICA, TAMANO_FUENTE, Font.BOLD)));
                celda.setHorizontalAlignment(Element.ALIGN_LEFT);
                tabla.addCell(celda);
            }
            for (Map<String, Object> f : filas) {
                for (Object valor : List.of(f.get("orden"), f.get("requisito"), f.get("archivo"), f.get("origen"),
                        f.get("sha256"))) {
                    tabla.addCell(new Phrase(String.valueOf(valor), new Font(Font.HELVETICA, TAMANO_FUENTE)));
                }
            }
            doc.add(tabla);
            doc.add(new Paragraph(filas.isEmpty() ? "El expediente aún no tiene archivos disponibles." : " ",
                    new Font(Font.HELVETICA, 10)));
        } catch (DocumentException ex) {
            throw new IllegalStateException("No se pudo generar el indice PDF", ex);
        } finally {
            doc.close();
        }
        return out.toByteArray();
    }
}
