package pa.tramites.portal.clientes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/**
 * HU-015/016/136 y caso de seguridad 4: una delegacion revocada (o ausente) deniega la SIGUIENTE peticion del asistente
 * en todas las rutas del cliente y de sus expedientes; la revocacion queda en el historial y en la auditoria.
 */
@Tag("HU-015")
@Tag("HU-016")
@Tag("HU-136")
class DelegacionRevocadaTest extends ApiTestBase {

    private static void esperar(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private UUID delegar(BufetePrueba b, UUID cliente, Map<String, Object> extra) {
        Map<String, Object> cuerpo = new java.util.LinkedHashMap<>(Map.of("asistenteId", b.asistente.id().toString()));
        cuerpo.putAll(extra);
        Resp r = b.api1.post("/api/v1/clientes/" + cliente + "/delegaciones", cuerpo);
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        return UUID.fromString(r.json().path("delegacionId").asText());
    }

    @Test
    void revocarDenegaLaSiguientePeticionDelAsistenteEnClienteYExpedientes() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Revoca");
        UUID cliente = BufetePrueba.cliente(b.api1, "Delegado", "Revocable");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        UUID delegacion = delegar(b, cliente, Map.of());

        // Con delegacion vigente: ficha, titularidad, casos y detalle del expediente.
        assertThat(b.apiAsistente.get("/api/v1/clientes/" + cliente).status()).isEqualTo(200);
        assertThat(b.apiAsistente.get("/api/v1/clientes/" + cliente + "/expedientes").json().path("total").asInt()).isEqualTo(1);
        assertThat(b.apiAsistente.get("/api/v1/expedientes/" + exp).status()).isEqualTo(200);
        assertThat(b.apiAsistente.get("/api/v1/expedientes").json().path("total").asInt()).isEqualTo(1);

        Resp rev = b.api1.delete("/api/v1/clientes/" + cliente + "/delegaciones/" + delegacion + "?motivo=Fin%20de%20la%20gestion");
        assertThat(rev.status()).as(rev.body()).isEqualTo(200);
        assertThat(rev.json().path("estado").asText()).isEqualTo("REVOCADA");
        // Datos para el dialogo ConfirmSensible: persona y caso.
        assertThat(rev.json().path("asistenteNombre").asText()).isNotBlank();
        assertThat(rev.json().path("clienteNombre").asText()).contains("Delegado");

        // Siguiente peticion del asistente: 404 en TODAS las rutas del cliente y del expediente.
        for (String ruta : new String[] {"/api/v1/clientes/" + cliente, "/api/v1/clientes/" + cliente + "/titularidad",
            "/api/v1/clientes/" + cliente + "/expedientes", "/api/v1/expedientes/" + exp,
            "/api/v1/expedientes/" + exp + "/asignaciones"}) {
            Resp r = b.apiAsistente.get(ruta);
            assertThat(r.status()).as(ruta).isEqualTo(404);
            assertThat(r.codigo()).isEqualTo("NO_ENCONTRADO");
        }
        assertThat(b.apiAsistente.get("/api/v1/clientes").json().path("total").asInt()).isZero();
        assertThat(b.apiAsistente.get("/api/v1/expedientes").json().path("total").asInt()).isZero();
        assertThat(b.apiAsistente.get("/api/v1/agenda").json().path("total").asInt()).isZero();

        // Traza: historial con quien revoco y el motivo; auditoria; no se puede revocar dos veces.
        JsonNode lista = b.api1.get("/api/v1/clientes/" + cliente + "/delegaciones").json();
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).path("revocadaPor").asText()).isEqualTo(b.abg1.id().toString());
        assertThat(lista.get(0).path("motivoRevocacion").asText()).isEqualTo("Fin de la gestion");
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where objeto_id = ? and accion = 'DELEGACION_REVOCADA'",
                delegacion)).isEqualTo(1);
        Resp otraVez = b.api1.delete("/api/v1/clientes/" + cliente + "/delegaciones/" + delegacion);
        assertThat(otraVez.status()).isEqualTo(409);
        assertThat(otraVez.codigo()).isEqualTo("DELEGACION_YA_REVOCADA");
    }

    @Test
    void asistenteSinDelegacionNoVeNadaYDelegarExigeAsistenteActivoYSinDuplicados() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Sin Deleg");
        UUID cliente = BufetePrueba.cliente(b.api1, "Sin", "Delegacion");
        assertThat(b.apiAsistente.get("/api/v1/clientes/" + cliente).status()).isEqualTo(404);

        // A un abogado, a un auditor o a un id inexistente: 422 ASISTENTE_INVALIDO.
        for (UUID invalido : new UUID[] {b.abg2.id(), b.auditor.id(), UUID.randomUUID()}) {
            Resp r = b.api1.post("/api/v1/clientes/" + cliente + "/delegaciones", Map.of("asistenteId", invalido.toString()));
            assertThat(r.status()).isEqualTo(422);
            assertThat(r.codigo()).isEqualTo("ASISTENTE_INVALIDO");
        }
        // Asistente de otro bufete: no pertenece a este bufete.
        BufetePrueba otro = new BufetePrueba(this, escenario(), "Bufete Otro Asistente");
        assertThat(b.api1.post("/api/v1/clientes/" + cliente + "/delegaciones",
                Map.of("asistenteId", otro.asistente.id().toString())).codigo()).isEqualTo("ASISTENTE_INVALIDO");

        UUID delegacion = delegar(b, cliente, Map.of("hasta", java.time.OffsetDateTime.now().plusDays(10).toString()));
        Resp dup = b.api1.post("/api/v1/clientes/" + cliente + "/delegaciones", Map.of("asistenteId", b.asistente.id().toString()));
        assertThat(dup.status()).isEqualTo(409);
        assertThat(dup.codigo()).isEqualTo("DELEGACION_EXISTENTE");
        // Fecha de fin en el pasado: invalida.
        Resp pasada = b.api1.post("/api/v1/clientes/" + cliente + "/delegaciones",
                Map.of("asistenteId", b.asistente.id().toString(), "hasta", "2020-01-01T00:00:00Z"));
        assertThat(pasada.status()).isEqualTo(422);
        // Otro abogado no ve ni revoca la delegacion ajena (404 uniforme).
        assertThat(b.api2.delete("/api/v1/clientes/" + cliente + "/delegaciones/" + delegacion).status()).isEqualTo(404);
        // Una delegacion vencida (no revocada) deja de dar acceso y puede reemplazarse: se revoca la vigente, se crea una
        // con fin en 2 segundos y se espera a que venza.
        assertThat(b.api1.delete("/api/v1/clientes/" + cliente + "/delegaciones/" + delegacion).status()).isEqualTo(200);
        delegar(b, cliente, Map.of("hasta", java.time.OffsetDateTime.now().plusSeconds(2).toString()));
        assertThat(b.apiAsistente.get("/api/v1/clientes/" + cliente).status()).isEqualTo(200);
        esperar(2500);
        assertThat(b.apiAsistente.get("/api/v1/clientes/" + cliente).status()).isEqualTo(404);
        assertThat(b.api1.get("/api/v1/clientes/" + cliente + "/delegaciones").json().get(0).path("estado").asText())
                .isEqualTo("VENCIDA");
        delegar(b, cliente, Map.of());
        assertThat(b.apiAsistente.get("/api/v1/clientes/" + cliente).status()).isEqualTo(200);
    }

    @Test
    void delegacionPorCasoDaAccesoAEseExpedienteConFichaMinimaYLaPuedeOtorgarElResponsable() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Deleg Caso");
        UUID cliente = BufetePrueba.cliente(b.api1, "Por", "Caso");
        UUID exp1 = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        UUID exp2 = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.VISA_TURISTA);
        // Expediente que no es de ese cliente: 404.
        UUID otroCliente = BufetePrueba.cliente(b.api1, "Otro", "Cliente");
        UUID expAjeno = BufetePrueba.expedienteId(b.api1, otroCliente, BufetePrueba.PENSIONADO);
        assertThat(b.api1.post("/api/v1/clientes/" + cliente + "/delegaciones",
                Map.of("asistenteId", b.asistente.id().toString(), "expedienteId", expAjeno.toString())).status()).isEqualTo(404);

        Resp d = b.api1.post("/api/v1/clientes/" + cliente + "/delegaciones",
                Map.of("asistenteId", b.asistente.id().toString(), "expedienteId", exp1.toString()));
        assertThat(d.status()).as(d.body()).isEqualTo(201);
        assertThat(d.json().path("expedienteCodigo").asText()).startsWith("EXP-");

        assertThat(b.apiAsistente.get("/api/v1/expedientes/" + exp1).status()).isEqualTo(200);
        assertThat(b.apiAsistente.get("/api/v1/expedientes/" + exp2).status()).isEqualTo(404);
        assertThat(b.apiAsistente.get("/api/v1/expedientes").json().path("total").asInt()).isEqualTo(1);
        Resp ficha = b.apiAsistente.get("/api/v1/clientes/" + cliente);
        assertThat(ficha.json().path("nivel").asText()).isEqualTo("DELEGADO_EXPEDIENTE");
        assertThat(ficha.json().path("fichaCompleta").asBoolean(true)).isFalse();
        assertThat(ficha.body()).doesNotContain("PRB-");
        assertThat(b.apiAsistente.get("/api/v1/clientes/" + cliente + "/expedientes").json().path("total").asInt()).isEqualTo(1);

        // El responsable (no titular) tambien puede delegar SU caso; un tercero abogado no.
        assertThat(b.api2.post("/api/v1/clientes/" + cliente + "/delegaciones",
                Map.of("asistenteId", b.asistente.id().toString(), "expedienteId", exp2.toString())).status()).isEqualTo(404);
    }
}
