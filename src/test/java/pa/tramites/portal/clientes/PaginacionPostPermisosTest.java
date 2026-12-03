package pa.tramites.portal.clientes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;

/** HU-032: paginacion y total calculados DESPUES de aplicar permisos y filtros. */
@Tag("HU-032")
class PaginacionPostPermisosTest extends ApiTestBase {

    @Test
    void totalYPaginasSoloContabilizanLoAutorizado() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Paginas");
        for (int i = 0; i < 7; i++) {
            BufetePrueba.cliente(b.api1, "Uno" + i, "Cartera");
        }
        for (int i = 0; i < 5; i++) {
            BufetePrueba.cliente(b.api2, "Dos" + i, "Cartera");
        }

        Set<String> vistos = new HashSet<>();
        Resp p0 = b.api1.get("/api/v1/clientes?page=0&size=3");
        assertThat(p0.json().path("total").asInt()).as("12 en el bufete, 7 autorizados").isEqualTo(7);
        assertThat(p0.json().path("items")).hasSize(3);
        assertThat(p0.json().path("page").asInt()).isZero();
        assertThat(p0.json().path("size").asInt()).isEqualTo(3);
        for (int pagina = 0; pagina < 3; pagina++) {
            Resp r = b.api1.get("/api/v1/clientes?page=" + pagina + "&size=3");
            for (JsonNode i : r.json().path("items")) {
                assertThat(i.path("titularId").asText()).isEqualTo(b.abg1.id().toString());
                assertThat(vistos.add(i.path("clienteId").asText())).as("sin repetidos entre paginas").isTrue();
            }
            assertThat(r.json().path("items").size()).isEqualTo(pagina < 2 ? 3 : 1);
        }
        assertThat(vistos).hasSize(7);
        assertThat(b.api1.get("/api/v1/clientes?page=3&size=3").json().path("items")).isEmpty();
        assertThat(b.api2.get("/api/v1/clientes").json().path("total").asInt()).isEqualTo(5);

        // El tamano se acota a 100 y el filtro cambia el total (no solo la pagina).
        assertThat(b.api1.get("/api/v1/clientes?size=100000").json().path("size").asInt()).isEqualTo(100);
        assertThat(b.api1.get("/api/v1/clientes?q=Uno3").json().path("total").asInt()).isEqualTo(1);
        // El administrador cuenta el bufete completo pero minimizado.
        Resp admin = b.apiAdmin.get("/api/v1/admin/cartera?size=5");
        assertThat(admin.json().path("total").asInt()).isEqualTo(12);
        assertThat(admin.json().path("items")).hasSize(5);
    }
}
