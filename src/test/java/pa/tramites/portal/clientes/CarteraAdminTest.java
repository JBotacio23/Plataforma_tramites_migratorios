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

/** HU-017: el administrador lista la cartera del bufete con datos minimizados (sin pasaporte ni contacto). */
@Tag("HU-017")
class CarteraAdminTest extends ApiTestBase {

    @Test
    void administradorVeNombreTitularYNumeroDeCasosSinDatosSensibles() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Admin Cartera");
        Map<String, Object> c1 = BufetePrueba.clienteJson("Visible", "Para Admin", 2);
        c1.put("ruex", "RUEX-ADM-1");
        c1.put("telefono", "+507 6000-0000");
        c1.put("emailContacto", "secreto@cliente.invalid");
        UUID id1 = UUID.fromString(b.api1.post("/api/v1/clientes", c1).json().path("clienteId").asText());
        BufetePrueba.cliente(b.api2, "Otro", "Cliente");
        BufetePrueba.expedienteId(b.api1, id1, BufetePrueba.MATRIMONIO);
        BufetePrueba.expedienteId(b.api1, id1, BufetePrueba.VISA_TURISTA);

        Resp r = b.apiAdmin.get("/api/v1/admin/cartera");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json().path("total").asInt()).isEqualTo(2);
        JsonNode fila = null;
        for (JsonNode i : r.json().path("items")) {
            if (i.path("clienteId").asText().equals(id1.toString())) {
                fila = i;
            }
        }
        assertThat(fila).isNotNull();
        assertThat(fila.path("titularNombre").asText()).isNotBlank();
        assertThat(fila.path("titularId").asText()).isEqualTo(b.abg1.id().toString());
        assertThat(fila.path("expedientes").asInt()).isEqualTo(2);
        assertThat(fila.path("expedientesAbiertos").asInt()).isEqualTo(2);
        // Minimizacion: nada de pasaporte, RUEX, telefono ni correo del cliente.
        assertThat(r.body()).doesNotContain(c1.get("pasaporte").toString()).doesNotContain("RUEX-ADM-1")
                .doesNotContain("6000-0000").doesNotContain("secreto@cliente.invalid").doesNotContain("pasaporte");

        // Filtros: por titular y por texto; el administrador de otro bufete no ve nada de este.
        assertThat(b.apiAdmin.get("/api/v1/admin/cartera?titularId=" + b.abg2.id()).json().path("total").asInt()).isEqualTo(1);
        assertThat(b.apiAdmin.get("/api/v1/admin/cartera?q=Visible").json().path("total").asInt()).isEqualTo(1);
        BufetePrueba otro = new BufetePrueba(this, escenario(), "Bufete Admin Otro");
        assertThat(otro.apiAdmin.get("/api/v1/admin/cartera").json().path("total").asInt()).isZero();
        // Y la lista de casos minimizada del administrador (sirve para reasignar responsables).
        Resp casos = b.apiAdmin.get("/api/v1/admin/expedientes?clienteId=" + id1);
        assertThat(casos.json().path("total").asInt()).isEqualTo(2);
        assertThat(casos.body()).doesNotContain(c1.get("pasaporte").toString());
    }
}
