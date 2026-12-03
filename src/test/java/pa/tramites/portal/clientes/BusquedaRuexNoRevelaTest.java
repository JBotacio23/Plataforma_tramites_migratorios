package pa.tramites.portal.clientes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;

/** HU-005 (buscar por nombre) y HU-006 (buscar por RUEX sin revelar clientes ajenos). */
@Tag("HU-005")
@Tag("HU-006")
class BusquedaRuexNoRevelaTest extends ApiTestBase {

    private static List<String> apellidos(Resp r) {
        List<String> n = new ArrayList<>();
        for (JsonNode i : r.json().path("items")) {
            n.add(i.path("apellidos").asText());
        }
        return n;
    }

    @Test
    void buscaPorNombreYApellidoParcialSinDistinguirMayusculasYConVariasPalabras() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Busqueda");
        BufetePrueba.cliente(b.api1, "Maria Fernanda", "Quintero Salas");
        BufetePrueba.cliente(b.api1, "Pedro", "Quintana");
        BufetePrueba.cliente(b.api1, "Juan", "Salas");

        assertThat(apellidos(b.api1.get("/api/v1/clientes?q=quint"))).containsExactlyInAnyOrder("Quintero Salas", "Quintana");
        assertThat(apellidos(b.api1.get("/api/v1/clientes?q=MARIA%20salas"))).containsExactly("Quintero Salas");
        assertThat(apellidos(b.api1.get("/api/v1/clientes?q=zzzz"))).isEmpty();
        // Los comodines de LIKE se escapan: "%" y "_" no son comodines.
        assertThat(apellidos(b.api1.get("/api/v1/clientes?q=%25"))).isEmpty();
        assertThat(apellidos(b.api1.get("/api/v1/clientes?q=_uint"))).isEmpty();
        // Intento de inyeccion SQL en la busqueda: tratado como texto.
        Resp inyeccion = b.api1.get("/api/v1/clientes?q=%27%20OR%201%3D1%20--");
        assertThat(inyeccion.status()).isEqualTo(200);
        assertThat(inyeccion.json().path("total").asInt()).isZero();
    }

    @Test
    void laBusquedaPorRuexSoloEncuentraClientesAutorizadosYNoRevelaLosAjenos() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Busqueda Ruex");
        UUID propio = BufetePrueba.cliente(b.api1, "Propio", "Cliente");
        UUID ajeno = BufetePrueba.cliente(b.api2, "Ajeno", "Cliente");
        assertThat(b.api1.put("/api/v1/clientes/" + propio + "/ruex", Map.of("ruex", "R-111", "revision", 1)).status()).isEqualTo(200);
        assertThat(b.api2.put("/api/v1/clientes/" + ajeno + "/ruex", Map.of("ruex", "R-222", "revision", 1)).status()).isEqualTo(200);

        Resp encontrado = b.api1.get("/api/v1/clientes?ruex=r-111");
        assertThat(encontrado.json().path("total").asInt()).isEqualTo(1);
        assertThat(encontrado.json().path("items").get(0).path("ruex").asText()).isEqualTo("R-111");

        // El RUEX de un cliente ajeno del mismo bufete responde IGUAL que un RUEX inexistente: lista vacia.
        Resp delAjeno = b.api1.get("/api/v1/clientes?ruex=R-222");
        Resp inexistente = b.api1.get("/api/v1/clientes?ruex=R-999");
        assertThat(delAjeno.status()).isEqualTo(inexistente.status());
        assertThat(delAjeno.body()).isEqualTo(inexistente.body());
        assertThat(delAjeno.json().path("total").asInt()).isZero();
        assertThat(delAjeno.body()).doesNotContain(ajeno.toString()).doesNotContain("Ajeno");
    }

    @Test
    void elRuexNoApareceEnLaFichaMinimaYElResponsableNoPuedeBuscarPorEl() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Ruex Minimo");
        UUID id = BufetePrueba.cliente(b.api1, "Con", "Ruex");
        b.api1.put("/api/v1/clientes/" + id + "/ruex", Map.of("ruex", "R-555", "revision", 1));
        // El administrador reasigna el responsable de un expediente de ese cliente a abogado2 (ficha minima para el).
        UUID exp = BufetePrueba.expedienteId(b.api1, id, BufetePrueba.MATRIMONIO);
        Resp ra = b.apiAdmin.post("/api/v1/expedientes/" + exp + "/responsable",
                Map.of("responsableId", b.abg2.id().toString(), "motivo", "Balance de carga", "revision", 1));
        assertThat(ra.status()).as(ra.body()).isEqualTo(200);

        Resp ficha = b.api2.get("/api/v1/clientes/" + id);
        assertThat(ficha.status()).isEqualTo(200);
        assertThat(ficha.json().path("nivel").asText()).isEqualTo("RESPONSABLE");
        assertThat(ficha.json().path("fichaCompleta").asBoolean(true)).isFalse();
        assertThat(ficha.body()).doesNotContain("R-555").doesNotContain("pasaporte").doesNotContain("PRB-");
        // No puede localizarlo por RUEX aunque el cliente le sea visible a nivel minimo.
        assertThat(b.api2.get("/api/v1/clientes?ruex=R-555").json().path("total").asInt()).isZero();
        // Si aparece en su cartera (nombre) pero sin RUEX.
        Resp lista = b.api2.get("/api/v1/clientes?q=Ruex");
        assertThat(lista.json().path("total").asInt()).isEqualTo(1);
        assertThat(lista.body()).doesNotContain("R-555");
    }
}
