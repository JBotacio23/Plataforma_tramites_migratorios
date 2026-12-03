package pa.tramites.portal.clientes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/** HU-002: registrar RUEX existente; unico por bufete; solo el titular lo registra o limpia. */
@Tag("HU-002")
class RuexDuplicadoTest extends ApiTestBase {

    private Map<String, Object> ruex(String valor, int revision) {
        return Map.of("ruex", valor, "revision", revision);
    }

    @Test
    void titularRegistraYLimpiaElRuexConRevisionYQuedaNormalizado() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Ruex");
        UUID id = BufetePrueba.cliente(b.api1, "Ana", "Mora");
        Resp r = b.api1.put("/api/v1/clientes/" + id + "/ruex", ruex("  e-8-100200 ", 1));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(r.json().path("ruex").asText()).isEqualTo("E-8-100200");
        assertThat(r.json().path("revision").asInt()).isEqualTo(2);
        // Un RUEX con simbolos no admitidos se rechaza; nunca se inventa uno.
        assertThat(b.api1.put("/api/v1/clientes/" + id + "/ruex", ruex("<script>", 2)).status()).isEqualTo(422);
        // Limpiar: ruex nulo.
        Resp limpia = b.api1.put("/api/v1/clientes/" + id + "/ruex", Map.of("revision", 2));
        assertThat(limpia.status()).as(limpia.body()).isEqualTo(200);
        assertThat(limpia.json().has("ruex")).isFalse();
        assertThat(Escenario.contar("select count(*) from portal.cliente_cambio where cliente_id = ? and campos = ARRAY['ruex']", id))
                .isEqualTo(2);
    }

    @Test
    void ruexDuplicadoEnElBufeteEs409PeroSePermiteEnOtroBufete() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Ruex Dup");
        BufetePrueba otro = new BufetePrueba(this, escenario(), "Bufete Ruex Otro");
        UUID c1 = BufetePrueba.cliente(b.api1, "Ana", "Mora");
        UUID c2 = BufetePrueba.cliente(b.api2, "Luis", "Paz");
        assertThat(b.api1.put("/api/v1/clientes/" + c1 + "/ruex", ruex("RUEX-777", 1)).status()).isEqualTo(200);
        Resp dup = b.api2.put("/api/v1/clientes/" + c2 + "/ruex", ruex("ruex-777", 1));
        assertThat(dup.status()).isEqualTo(409);
        assertThat(dup.codigo()).isEqualTo("RUEX_DUPLICADO");
        // Alta con RUEX duplicado tambien es 409.
        Map<String, Object> alta = BufetePrueba.clienteJson("Eva", "Rios", 2);
        alta.put("ruex", "RUEX-777");
        assertThat(b.api2.post("/api/v1/clientes", alta).codigo()).isEqualTo("RUEX_DUPLICADO");
        // En otro bufete el mismo RUEX es independiente.
        UUID c3 = BufetePrueba.cliente(otro.api1, "Otra", "Persona");
        assertThat(otro.api1.put("/api/v1/clientes/" + c3 + "/ruex", ruex("RUEX-777", 1)).status()).isEqualTo(200);
    }

    @Test
    void soloElTitularEditaElRuex() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Ruex Perm");
        UUID id = BufetePrueba.cliente(b.api1, "Ana", "Mora");
        // Otro abogado: el cliente ni siquiera es visible (404 uniforme).
        assertThat(b.api2.put("/api/v1/clientes/" + id + "/ruex", ruex("X-1000", 1)).status()).isEqualTo(404);
        // Asistente delegado con edicion: puede corregir datos pero NO el RUEX.
        assertThat(b.api1.post("/api/v1/clientes/" + id + "/delegaciones",
                Map.of("asistenteId", b.asistente.id().toString(), "permiteEdicion", true)).status()).isEqualTo(201);
        assertThat(b.apiAsistente.put("/api/v1/clientes/" + id + "/ruex", ruex("X-1000", 1)).status()).isEqualTo(403);
        // Revision obsoleta: 409 con la vigente y sin cambios.
        Resp obsoleta = b.api1.put("/api/v1/clientes/" + id + "/ruex", ruex("X-1000", 9));
        assertThat(obsoleta.status()).isEqualTo(409);
        assertThat(obsoleta.json().path("revisionVigente").asInt()).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.cliente where cliente_id = ? and ruex is null", id)).isEqualTo(1);
    }
}
