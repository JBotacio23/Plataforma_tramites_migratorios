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

/** HU-003: identidad duplicada por (bufete, nacionalidad, pasaporte normalizado), sin revelar clientes ajenos. */
@Tag("HU-003")
class IdentidadDuplicadaTest extends ApiTestBase {

    private Map<String, Object> cliente(String pasaporte, int nacionalidad) {
        Map<String, Object> m = BufetePrueba.clienteJson("Pedro", "Gil", nacionalidad);
        m.put("pasaporte", pasaporte);
        return m;
    }

    @Test
    void elPrechequeoNormalizaMayusculasEspaciosYGuiones() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Dup");
        String unico = "ZZ" + (System.nanoTime() % 1_000_000);
        assertThat(b.api1.post("/api/v1/clientes", cliente(unico, 2)).status()).isEqualTo(201);

        Resp sinDup = b.api1.get("/api/v1/clientes/duplicado?nacionalidad=2&pasaporte=QQ" + unico);
        assertThat(sinDup.status()).isEqualTo(200);
        assertThat(sinDup.json().path("duplicado").asBoolean()).isFalse();

        // Misma identidad con otro formato: minusculas, guion y espacios.
        String escrito = (unico.substring(0, 2) + "-" + unico.substring(2)).toLowerCase() + " ";
        Resp dup = b.api1.get("/api/v1/clientes/duplicado?nacionalidad=2&pasaporte=" + escrito.replace(" ", "%20"));
        assertThat(dup.json().path("duplicado").asBoolean()).as(dup.body()).isTrue();
        assertThat(dup.json().path("accesible").asBoolean()).isTrue();
        assertThat(dup.json().path("clienteId").asText()).matches("[0-9a-f-]{36}");

        // Otra nacionalidad no es duplicado.
        assertThat(b.api1.get("/api/v1/clientes/duplicado?nacionalidad=3&pasaporte=" + unico).json().path("duplicado").asBoolean())
                .isFalse();
    }

    @Test
    void crearConIdentidadDuplicadaEs409YNoRevelaClientesAjenos() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Dup Ajeno");
        String pas = "AJ-" + (System.nanoTime() % 1_000_000);
        Resp creado = b.api1.post("/api/v1/clientes", cliente(pas, 2));
        assertThat(creado.status()).isEqualTo(201);
        String idDe1 = creado.json().path("clienteId").asText();

        // El mismo abogado: 409 con el id de su cliente para que la UI lo abra.
        Resp propio = b.api1.post("/api/v1/clientes", cliente(pas.toLowerCase().replace("-", " "), 2));
        assertThat(propio.status()).isEqualTo(409);
        assertThat(propio.codigo()).isEqualTo("IDENTIDAD_DUPLICADA");
        assertThat(propio.json().path("clienteId").asText()).isEqualTo(idDe1);

        // Otro abogado del bufete: 409 pero SIN id ni nombre del cliente ajeno.
        Resp ajeno = b.api2.post("/api/v1/clientes", cliente(pas, 2));
        assertThat(ajeno.status()).isEqualTo(409);
        assertThat(ajeno.codigo()).isEqualTo("IDENTIDAD_DUPLICADA");
        assertThat(ajeno.body()).doesNotContain(idDe1).doesNotContain("Pedro").doesNotContain("Gil");
        Resp pre = b.api2.get("/api/v1/clientes/duplicado?nacionalidad=2&pasaporte=" + pas);
        assertThat(pre.json().path("duplicado").asBoolean()).isTrue();
        assertThat(pre.json().path("accesible").asBoolean()).isFalse();
        assertThat(pre.body()).doesNotContain(idDe1).doesNotContain("Pedro");
    }

    @Test
    void laIdentidadEsIndependienteEntreBufetesYLaBdLaGarantiza() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Dup A");
        BufetePrueba otro = new BufetePrueba(this, escenario(), "Bufete Dup B");
        String pas = "IN-" + (System.nanoTime() % 1_000_000);
        assertThat(b.api1.post("/api/v1/clientes", cliente(pas, 2)).status()).isEqualTo(201);
        assertThat(otro.api1.post("/api/v1/clientes", cliente(pas, 2)).status()).isEqualTo(201);

        // BD: la restriccion unica con el pasaporte normalizado por trigger rechaza el duplicado aun sin pasar por la API.
        UUID cliente = UUID.fromString(b.api1.get("/api/v1/clientes?q=Pedro").json().path("items").get(0).path("clienteId").asText());
        var r = pa.tramites.portal.testsupport.AccesoSql.ejecutar(b.id, """
                INSERT INTO portal.cliente (bufete_id, nombres, apellidos, nacionalidad_id, pasaporte, abogado_titular_id)
                VALUES (?, 'Dup', 'Licado', 2, ?, ?)""", b.id, pas.toLowerCase().replace("-", " . "), b.abg1.id());
        assertThat(r.fallo()).isTrue();
        assertThat(r.sqlState()).isEqualTo("23505");
        assertThat(cliente).isNotNull();
        assertThat(Escenario.contar("select count(*) from portal.cliente where bufete_id = ? and pasaporte_norm = ?", b.id,
                pas.replace("-", "").toUpperCase())).isEqualTo(1);
    }
}
