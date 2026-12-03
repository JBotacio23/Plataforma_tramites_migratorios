package pa.tramites.portal.documentos;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Binario;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Archivos;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.FormularioPrueba;

/** Reglas criticas de F5/F6: aislamiento de descargas, poder, autoaprobacion, cuarentena y formulario. */
@Tag("HU-062")
@Tag("HU-039")
@Tag("HU-070")
@Tag("HU-052")
class ReglasCriticasF5F6Test extends ApiTestBase {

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
    void descargaDeIdAjenoRespondeIgualQueInexistente() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Doc A");
        BufetePrueba otro = new BufetePrueba(this, escenario(), "Bufete Doc B");
        UUID exp = BufetePrueba.expedienteId(b.api1, BufetePrueba.cliente(b.api1, "Doc", "Uno"), BufetePrueba.MATRIMONIO);
        byte[] pdf = Archivos.pdf();
        Resp subida = subir(b.api1, exp, "DOC_PASAPORTE", "pasaporte.pdf", pdf);
        assertThat(subida.status()).as(subida.body()).isEqualTo(201);
        assertThat(subida.json().at("/adjunto/estado").asText()).isEqualTo("EN_REVISION");
        assertThat(subida.body()).contains("\"coincide\":null");
        assertThat(subida.json().at("/documento/sha256").asText()).isEqualTo(Archivos.sha256Hex(pdf));
        String adjunto = subida.json().at("/adjunto/id").asText();

        Binario ok = b.api1.getBinario("/api/v1/adjuntos/" + adjunto + "/contenido");
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.cuerpo()).isEqualTo(pdf);
        assertThat(ok.cabecera("Content-Disposition")).startsWith("attachment");
        assertThat(ok.cabecera("X-Content-Type-Options")).isEqualTo("nosniff");

        String inexistente = b.api1.getBinario("/api/v1/adjuntos/" + UUID.randomUUID() + "/contenido").texto()
                .replaceAll("\"correlacion\":\"[^\"]*\"", "");
        for (ApiClient atacante : List.of(b.api2, otro.api1, b.apiAdmin, b.apiAsistente)) {
            Binario r = atacante.getBinario("/api/v1/adjuntos/" + adjunto + "/contenido");
            assertThat(r.status()).isEqualTo(404);
            assertThat(r.texto().replaceAll("\"correlacion\":\"[^\"]*\"", "")).isEqualTo(inexistente);
        }
        Binario ruex = b.api2.getBinario("/api/v1/adjuntos/E-8-100200/contenido");
        assertThat(ruex.status()).isEqualTo(404);
        assertThat(b.api2.getBinario("/api/v1/documentos/" + subida.json().at("/documento/id").asText() + "/contenido")
                .status()).isEqualTo(404);
    }

    @Test
    void cuarentenaYRechazoNuncaSeSirven() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Cuarentena");
        UUID exp = BufetePrueba.expedienteId(b.api1, BufetePrueba.cliente(b.api1, "Doc", "Dos"), BufetePrueba.MATRIMONIO);
        Resp js = subir(b.api1, exp, "DOC_PASAPORTE", "p.pdf", Archivos.pdfConJavascript());
        assertThat(js.status()).isEqualTo(201);
        assertThat(js.json().at("/documento/estadoSeguridad").asText()).isEqualTo("CUARENTENA");
        Binario bloqueado = b.api1.getBinario("/api/v1/adjuntos/" + js.json().at("/adjunto/id").asText() + "/contenido");
        assertThat(bloqueado.status()).isEqualTo(409);
        assertThat(bloqueado.texto()).contains("ARCHIVO_NO_DISPONIBLE");

        Resp eicar = subir(b.api1, exp, "DOC_ANTECEDENTES", "a.pdf", Archivos.pdfConEicar());
        assertThat(eicar.status()).isEqualTo(422);
        assertThat(eicar.codigo()).isEqualTo("ARCHIVO_RECHAZADO");
        assertThat(Escenario.contar("select count(*) from portal.documento_blob where documento_id = ?::uuid",
                eicar.json().path("documentoId").asText())).isZero();
        assertThat(b.apiAdmin.get("/api/v1/documentos/cuarentena").json().path("total").asInt()).isGreaterThanOrEqualTo(2);
        assertThat(b.api1.get("/api/v1/documentos/cuarentena").status()).isEqualTo(403);

        Resp enganosa = subir(b.api1, exp, "DOC_ANTECEDENTES", "a.pdf", Archivos.ejecutable());
        assertThat(enganosa.codigo()).isEqualTo("EXTENSION_ENGANOSA");
        Resp grande = subir(b.api1, exp, "DOC_ANTECEDENTES", "a.pdf", Archivos.grande(11 * 1024 * 1024));
        assertThat(grande.status()).isEqualTo(413);
        assertThat(requisitoEstado(b.api1, exp, "DOC_ANTECEDENTES")).isEqualTo("SIN_EVIDENCIA");
    }

    private String requisitoEstado(ApiClient api, UUID exp, String codigo) {
        for (JsonNode r : api.get("/api/v1/expedientes/" + exp + "/adjuntos").json().path("requisitos")) {
            if (codigo.equals(r.path("codigo").asText())) {
                return r.path("estado").asText();
            }
        }
        return null;
    }

    @Test
    void poderPendienteVencidoYAutoaprobacion() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Poder");
        UUID cliente = BufetePrueba.cliente(b.api1, "Poder", "Uno");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        Resp reg = b.api1.post("/api/v1/clientes/" + cliente + "/poderes", Map.of("alcance", "Trámites", "facultades",
                List.of("PRESENTAR_SOLICITUD"), "hasta", BufetePrueba.hoy().plusDays(30).toString(),
                "referenciaDocumental", "REF-1"));
        assertThat(reg.status()).as(reg.body()).isEqualTo(201);
        assertThat(reg.json().path("estado").asText()).isEqualTo("EN_REVISION");
        String poder = reg.json().path("id").asText();

        // Preparar con poder pendiente: permitido; actuar: no.
        assertThat(FormularioPrueba.guardar(b.api1, exp, Map.of("nombres", "Ana"), 1).status()).isEqualTo(200);
        JsonNode actuar = b.api1.get("/api/v1/expedientes/" + exp + "/puede-actuar").json();
        assertThat(actuar.path("puede").asBoolean()).isFalse();
        assertThat(actuar.at("/motivos/0/codigo").asText()).isEqualTo("PODER_EN_REVISION");

        // Autoaprobacion: quien registro no decide (aunque sea revisor); un abogado sin rol de revisor tampoco.
        assertThat(b.api1.post("/api/v1/poderes/" + poder + "/decision", Map.of("decision", "APROBAR", "revision", 1)).status())
                .isEqualTo(403);
        assertThat(b.apiRevisor.post("/api/v1/poderes/" + poder + "/decision", Map.of("decision", "RECHAZAR", "revision", 1))
                .codigo()).isEqualTo("MOTIVO_REQUERIDO");
        Resp aprobado = b.apiRevisor.post("/api/v1/poderes/" + poder + "/decision", Map.of("decision", "APROBAR", "revision", 1));
        assertThat(aprobado.status()).as(aprobado.body()).isEqualTo(200);
        assertThat(aprobado.json().path("vigencia").asText()).isEqualTo("VIGENTE");
        assertThat(b.api1.get("/api/v1/expedientes/" + exp + "/puede-actuar").json().path("puede").asBoolean()).isTrue();
        assertThat(AccesoSql.contar(b.id, "select count(*) from (select 1 where portal.fn_puede_actuar(?::uuid, current_date, null)) x",
                exp.toString())).isEqualTo(1);

        // El revisor registra un poder propio: no puede aprobarlo (AUTOAPROBACION_PROHIBIDA).
        UUID clienteRev = BufetePrueba.cliente(b.apiRevisor, "Poder", "Rev");
        Resp propio = b.apiRevisor.post("/api/v1/clientes/" + clienteRev + "/poderes", Map.of("alcance", "X", "facultades",
                List.of("PRESENTAR_SOLICITUD"), "referenciaDocumental", "R"));
        Resp auto = b.apiRevisor.post("/api/v1/poderes/" + propio.json().path("id").asText() + "/decision",
                Map.of("decision", "APROBAR", "revision", 1));
        assertThat(auto.status()).isEqualTo(403);
        assertThat(auto.codigo()).isEqualTo("AUTOAPROBACION_PROHIBIDA");

        // Vencido: se calcula por fecha y bloquea actuar sin mutar el estado.
        Escenario.ejecutar("ALTER TABLE portal.representacion DISABLE TRIGGER tg_representacion_a_validar");
        try {
            Escenario.ejecutar("UPDATE portal.representacion SET desde = ?, hasta = ? WHERE representacion_id = ?::uuid",
                    LocalDate.now().minusDays(50), LocalDate.now().minusDays(1), poder);
        } finally {
            Escenario.ejecutar("ALTER TABLE portal.representacion ENABLE TRIGGER tg_representacion_a_validar");
        }
        JsonNode vencido = b.api1.get("/api/v1/clientes/" + cliente + "/poderes").json().get(0);
        assertThat(vencido.path("estado").asText()).isEqualTo("APROBADA");
        assertThat(vencido.path("vigencia").asText()).isEqualTo("VENCIDO");
        assertThat(b.api1.get("/api/v1/expedientes/" + exp + "/puede-actuar").json().at("/motivos/0/codigo").asText())
                .isEqualTo("PODER_VENCIDO");
        assertThat(AccesoSql.contar(b.id, "select count(*) from (select 1 where portal.fn_puede_actuar(?::uuid, current_date, null)) x",
                exp.toString())).isZero();
        // Un tercero sin relacion no ve el poder.
        assertThat(b.api2.get("/api/v1/poderes/" + poder).status()).isEqualTo(404);
    }

    @Test
    void autorizacionExigeFinalidadYAvisoVigente() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Autoriz");
        UUID cliente = BufetePrueba.cliente(b.api1, "Aut", "Uno");
        String version = b.api1.get("/api/v1/privacidad/aviso-vigente").json().path("version").asText();
        Map<String, Object> sinFinalidad = Map.of("finalidad", "", "baseAplicable", "Consentimiento", "avisoVersion", version,
                "confirmaAviso", true, "entidades", List.of("TE"));
        assertThat(b.api1.post("/api/v1/clientes/" + cliente + "/autorizaciones-consulta", sinFinalidad).status()).isEqualTo(422);
        Map<String, Object> bien = Map.of("finalidad", "Verificar identidad", "baseAplicable", "Consentimiento",
                "avisoVersion", version, "confirmaAviso", true, "entidades", List.of("TE"));
        Resp ok = b.api1.post("/api/v1/clientes/" + cliente + "/autorizaciones-consulta", bien);
        assertThat(ok.status()).as(ok.body()).isEqualTo(201);
        assertThat(ok.json().path("ipRegistro").asText()).isNotBlank();
        assertThat(ok.json().path("avisoVersion").asText()).isEqualTo(version);
        assertThat(b.api2.get("/api/v1/clientes/" + cliente + "/autorizaciones-consulta").status()).isEqualTo(404);
        assertThat(b.api1.post("/api/v1/autorizaciones-consulta/" + ok.json().path("id").asText() + "/revocar",
                Map.of("motivo", "Retirada")).json().path("estado").asText()).isEqualTo("REVOCADA");
    }

    @Test
    void asistenteConDelegacionRevocadaPierdeFormularioYDescarga() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Delegado");
        UUID cliente = BufetePrueba.cliente(b.api1, "Del", "Uno");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        Resp subida = subir(b.api1, exp, "DOC_PASAPORTE", "p.pdf", Archivos.pdf());
        String adjunto = subida.json().at("/adjunto/id").asText();
        assertThat(b.apiAsistente.get("/api/v1/expedientes/" + exp + "/formulario").status()).isEqualTo(404);
        Resp del = b.api1.post("/api/v1/clientes/" + cliente + "/delegaciones", Map.of("asistenteId", b.asistente.id().toString()));
        assertThat(del.status()).as(del.body()).isEqualTo(201);
        assertThat(b.apiAsistente.get("/api/v1/expedientes/" + exp + "/formulario").status()).isEqualTo(200);
        assertThat(b.apiAsistente.getBinario("/api/v1/adjuntos/" + adjunto + "/contenido").status()).isEqualTo(200);
        b.api1.delete("/api/v1/clientes/" + cliente + "/delegaciones/" + del.json().path("delegacionId").asText());
        assertThat(b.apiAsistente.getBinario("/api/v1/adjuntos/" + adjunto + "/contenido").status()).isEqualTo(404);
        assertThat(Rol.values()).isNotEmpty();
    }
}
