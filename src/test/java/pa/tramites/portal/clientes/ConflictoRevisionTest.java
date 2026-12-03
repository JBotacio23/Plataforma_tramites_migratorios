package pa.tramites.portal.clientes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/** HU-008 (corregir datos del cliente) y HU-031 (guardar cambios con version: 409 CONFLICTO_REVISION). */
@Tag("HU-008")
@Tag("HU-031")
class ConflictoRevisionTest extends ApiTestBase {

    private Map<String, Object> edicion(String nombres, String apellidos, int revision) {
        Map<String, Object> m = BufetePrueba.clienteJson(nombres, apellidos, 2);
        m.put("pasaporte", "PASAPORTE-CORREGIDO-1");
        m.put("revision", revision);
        return m;
    }

    @Test
    void correccionIncrementaLaRevisionYRegistraSoloNombresDeCampos() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Correccion");
        UUID id = BufetePrueba.cliente(b.api1, "Antes", "Original");
        Resp r = b.api1.put("/api/v1/clientes/" + id, edicion("Despues", "Original", 1));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(r.json().path("nombres").asText()).isEqualTo("Despues");
        assertThat(r.json().path("revision").asInt()).isEqualTo(2);

        // Bitacora: SOLO nombres de campos (minimizacion), con el actor; nunca los valores.
        String campos = (String) Escenario.escalar("select array_to_string(campos, ',') from portal.cliente_cambio "
                + "where cliente_id = ? and actor_id = ?", id, b.abg1.id());
        assertThat(campos).contains("nombres").contains("pasaporte").doesNotContain("Despues").doesNotContain("CORREGIDO");
        String auditoria = (String) Escenario.escalar("select detalle::text from portal.auditoria_evento "
                + "where objeto_id = ? and accion = 'CLIENTE_ACTUALIZADO'", id);
        assertThat(auditoria).contains("nombres").doesNotContain("Despues").doesNotContain("CORREGIDO");

        // Sin cambios reales: no sube la revision ni escribe bitacora.
        Resp igual = b.api1.put("/api/v1/clientes/" + id, edicion("Despues", "Original", 2));
        assertThat(igual.status()).isEqualTo(200);
        assertThat(igual.json().path("revision").asInt()).isEqualTo(2);
        assertThat(Escenario.contar("select count(*) from portal.cliente_cambio where cliente_id = ?", id)).isEqualTo(1);
    }

    @Test
    void dosEdicionesConLaMismaRevisionLaSegundaEs409ConLaRevisionVigenteYDatosIntactos() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Conflicto");
        UUID id = BufetePrueba.cliente(b.api1, "Concurrente", "Base");
        // Una asistente con delegacion y edicion y el titular leen la misma revision.
        assertThat(b.api1.post("/api/v1/clientes/" + id + "/delegaciones",
                Map.of("asistenteId", b.asistente.id().toString(), "permiteEdicion", true)).status()).isEqualTo(201);

        Resp primera = b.apiAsistente.put("/api/v1/clientes/" + id, edicion("DeLaAsistente", "Base", 1));
        assertThat(primera.status()).as(primera.body()).isEqualTo(200);

        Resp segunda = b.api1.put("/api/v1/clientes/" + id, edicion("DelTitular", "Base", 1));
        assertThat(segunda.status()).isEqualTo(409);
        assertThat(segunda.codigo()).isEqualTo("CONFLICTO_REVISION");
        assertThat(segunda.json().path("revisionVigente").asInt()).isEqualTo(2);
        // Los datos guardados por la primera persona siguen intactos; el titular puede recargar y reintentar.
        assertThat(b.api1.get("/api/v1/clientes/" + id).json().path("nombres").asText()).isEqualTo("DeLaAsistente");
        assertThat(b.api1.put("/api/v1/clientes/" + id, edicion("DelTitular", "Base", 2)).status()).isEqualTo(200);
    }

    @Test
    void ifMatchEsEquivalenteAlCampoRevision() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete IfMatch");
        UUID id = BufetePrueba.cliente(b.api1, "Cabecera", "Version");
        Map<String, Object> sinRevision = BufetePrueba.clienteJson("ViaHeader", "Version", 2);
        // Sin revision en ningun lado: 422 REVISION_REQUERIDA.
        Resp falta = b.api1.put("/api/v1/clientes/" + id, sinRevision);
        assertThat(falta.status()).isEqualTo(422);
        assertThat(falta.codigo()).isEqualTo("REVISION_REQUERIDA");
        // If-Match obsoleto: 409; vigente: 200.
        Resp obsoleta = b.api1.enviar("PUT", "/api/v1/clientes/" + id, sinRevision, true, Map.of("If-Match", "\"7\""));
        assertThat(obsoleta.status()).isEqualTo(409);
        Resp ok = b.api1.enviar("PUT", "/api/v1/clientes/" + id, sinRevision, true, Map.of("If-Match", "\"1\""));
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(ok.json().path("nombres").asText()).isEqualTo("ViaHeader");
        Resp invalida = b.api1.enviar("PUT", "/api/v1/clientes/" + id, sinRevision, true, Map.of("If-Match", "abc"));
        assertThat(invalida.codigo()).isEqualTo("REVISION_INVALIDA");
    }

    @Test
    void elConflictoTambienAplicaAExpedientesYAlAjusteDeAlertas() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Conflicto Exp");
        UUID cliente = BufetePrueba.cliente(b.api1, "Exp", "Conflicto");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.PENSIONADO);
        String fecha = BufetePrueba.hoy().plusDays(30).toString();
        ApiClient api = b.api1;
        assertThat(api.post("/api/v1/expedientes/" + exp + "/vencimiento",
                Map.of("venceEn", fecha, "motivo", "Primera", "revision", 1)).status()).isEqualTo(200);
        Resp obsoleto = api.post("/api/v1/expedientes/" + exp + "/vencimiento",
                Map.of("venceEn", fecha, "motivo", "Segunda con revision vieja", "revision", 1));
        assertThat(obsoleto.status()).isEqualTo(409);
        assertThat(obsoleto.json().path("revisionVigente").asInt()).isEqualTo(2);
        assertThat(Escenario.escalar("select vence_motivo from portal.expediente where expediente_id = ?", exp)).isEqualTo("Primera");

        Resp ajuste = b.apiAdmin.get("/api/v1/bufete/ajustes/alertas");
        int revision = ajuste.json().path("revision").asInt();
        assertThat(b.apiAdmin.put("/api/v1/bufete/ajustes/alertas", Map.of("umbralAlertaDias", 10, "revision", revision)).status())
                .isEqualTo(200);
        assertThat(b.apiAdmin.put("/api/v1/bufete/ajustes/alertas", Map.of("umbralAlertaDias", 12, "revision", revision)).status())
                .isEqualTo(409);
    }
}
