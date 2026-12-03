package pa.tramites.portal.documentos;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Archivos;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/** Un archivo por documento solicitado y PDF con contenido, por la API (DOC-01, DOC-03, DOC-08). */
@Tag("HU-059")
@Tag("HU-060")
class ValidacionPdfApiTest extends ApiTestBase {

    private UUID requisito(ApiClient api, UUID exp, String codigo) {
        for (JsonNode r : api.get("/api/v1/expedientes/" + exp + "/adjuntos").json().path("requisitos")) {
            if (codigo.equals(r.path("codigo").asText())) {
                return UUID.fromString(r.path("requisitoId").asText());
            }
        }
        throw new IllegalStateException("Sin requisito " + codigo);
    }

    private Resp subir(ApiClient api, UUID exp, String codigo, String nombre, byte[] bytes) {
        return api.subir("/api/v1/expedientes/" + exp + "/requisitos/" + requisito(api, exp, codigo) + "/adjuntos", nombre, bytes);
    }

    @Test
    void pdfEnBlancoYConDemasiadasPaginasSeRechazanSinGuardarNada() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete PDF A");
        UUID exp = BufetePrueba.expedienteId(b.api1, BufetePrueba.cliente(b.api1, "Pdf", "Uno"), BufetePrueba.MATRIMONIO);

        Resp blanco = subir(b.api1, exp, "DOC_PASAPORTE", "pasaporte.pdf", Archivos.pdfEnBlanco(2));
        assertThat(blanco.status()).as(blanco.body()).isEqualTo(422);
        assertThat(blanco.codigo()).isEqualTo("PDF_VACIO");

        // Antecedentes penales admite 6 paginas (application.yml): 7 sugiere varios documentos juntos.
        Resp largo = subir(b.api1, exp, "DOC_ANTECEDENTES", "antecedentes.pdf", Archivos.pdfConPaginas(7, "Antecedentes"));
        assertThat(largo.status()).as(largo.body()).isEqualTo(422);
        assertThat(largo.codigo()).isEqualTo("PDF_DEMASIADAS_PAGINAS");

        assertThat(Escenario.contar("SELECT count(*) FROM portal.documento WHERE cliente_id ="
                + " (SELECT cliente_id FROM portal.expediente WHERE expediente_id = ?)", exp)).isZero();

        Resp escaneo = subir(b.api1, exp, "DOC_PASAPORTE", "pasaporte.pdf", Archivos.pdfSoloImagen());
        assertThat(escaneo.status()).as("un escaneo sin texto pero con contenido pasa: " + escaneo.body()).isEqualTo(201);
    }

    @Test
    void elMismoArchivoNoRespaldaDosRequisitosDelExpediente() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete PDF B");
        UUID exp = BufetePrueba.expedienteId(b.api1, BufetePrueba.cliente(b.api1, "Pdf", "Dos"), BufetePrueba.MATRIMONIO);
        byte[] pdf = Archivos.pdf("Pasaporte y antecedentes en uno");

        Resp primero = subir(b.api1, exp, "DOC_PASAPORTE", "pasaporte.pdf", pdf);
        assertThat(primero.status()).as(primero.body()).isEqualTo(201);

        Resp repetido = subir(b.api1, exp, "DOC_ANTECEDENTES", "antecedentes.pdf", pdf);
        assertThat(repetido.status()).as(repetido.body()).isEqualTo(409);
        assertThat(repetido.codigo()).isEqualTo("DOCUMENTO_DUPLICADO");

        // Reemplazar el del pasaporte por el mismo archivo es del MISMO requisito: no cuenta como duplicado.
        String adjunto = primero.json().at("/adjunto/id").asText();
        Resp reemplazo = b.api1.subir("/api/v1/adjuntos/" + adjunto + "/reemplazar", "pasaporte-2.pdf", pdf);
        assertThat(reemplazo.status()).as(reemplazo.body()).isIn(200, 201);

        // Reutilizar el documento del pasaporte para antecedentes tambien se bloquea.
        String documento = reemplazo.json().at("/documento/id").asText();
        Resp reutilizado = b.api1.post("/api/v1/expedientes/" + exp + "/requisitos/"
                + requisito(b.api1, exp, "DOC_ANTECEDENTES") + "/reutilizar", java.util.Map.of("documentoId", documento));
        assertThat(reutilizado.status()).as(reutilizado.body()).isEqualTo(409);
        assertThat(reutilizado.codigo()).isEqualTo("DOCUMENTO_DUPLICADO");
    }
}
