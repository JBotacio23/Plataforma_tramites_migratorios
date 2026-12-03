package pa.tramites.portal.equipo;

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

/** EQP-14 con datos reales (HU-159) y EQP-15 con filtro de idoneidad (HU-010): reasignar antes de desactivar. */
@Tag("HU-159")
@Tag("HU-010")
class CasosPendientesTest extends ApiTestBase {

    @Test
    void listaClientesYExpedientesDelIntegranteSinDatosSensiblesYSeVaciaAlReasignar() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Pendientes");
        UUID c1 = BufetePrueba.cliente(b.api1, "Pendiente", "Uno");
        UUID c2 = BufetePrueba.cliente(b.api1, "Pendiente", "Dos");
        UUID exp = BufetePrueba.expedienteId(b.api1, c1, BufetePrueba.MATRIMONIO);
        BufetePrueba.cliente(b.api2, "De", "Otro");

        Resp r = b.apiAdmin.get("/api/v1/equipo/miembros/" + b.abg1.id() + "/casos-pendientes");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json().path("miembroId").asText()).isEqualTo(b.abg1.id().toString());
        assertThat(r.json().path("clientes")).hasSize(2);
        assertThat(r.json().path("expedientes")).hasSize(1);
        assertThat(r.json().path("total").asInt()).isEqualTo(3);
        assertThat(r.json().path("expedientes").get(0).path("codigo").asText()).startsWith("EXP-");
        assertThat(r.json().path("clientes").get(0).path("titularNombre").asText()).isNotBlank();
        // Minimizacion: nada de pasaportes ni contacto del cliente.
        assertThat(r.body()).doesNotContain("PRB-").doesNotContain("pasaporte");
        assertThat(b.apiAdmin.get("/api/v1/equipo/miembros/" + b.abg2.id() + "/casos-pendientes").json().path("clientes")).hasSize(1);

        // Se reasigna todo (CLI-07 y EXP-04) y la lista se vacia: ya puede desactivarse.
        for (UUID c : new UUID[] {c1, c2}) {
            assertThat(b.apiAdmin.post("/api/v1/clientes/" + c + "/titular",
                    Map.of("titularId", b.abg2.id().toString(), "motivo", "Salida del abogado")).status()).isEqualTo(200);
        }
        assertThat(b.apiAdmin.post("/api/v1/expedientes/" + exp + "/responsable",
                Map.of("responsableId", b.abg2.id().toString(), "motivo", "Salida del abogado", "revision", 1)).status())
                .isEqualTo(200);
        JsonNode vacio = b.apiAdmin.get("/api/v1/equipo/miembros/" + b.abg1.id() + "/casos-pendientes").json();
        assertThat(vacio.path("total").asInt()).isZero();
        assertThat(b.apiAdmin.post("/api/v1/equipo/miembros/" + b.abg1.id() + "/desactivar", null).status()).isEqualTo(200);
        // Sus casos se conservan con el nuevo titular; abogado2 los ve.
        assertThat(b.api2.get("/api/v1/clientes").json().path("total").asInt()).isEqualTo(3);
        assertThat(Escenario.contar("select count(*) from portal.cliente where bufete_id = ?", b.id)).isEqualTo(3);
        // Ni el abogado ni otro bufete acceden a EQP-14.
        assertThat(b.api2.get("/api/v1/equipo/miembros/" + b.abg1.id() + "/casos-pendientes").status()).isEqualTo(403);
        BufetePrueba otro = new BufetePrueba(this, escenario(), "Bufete Pendientes Otro");
        assertThat(otro.apiAdmin.get("/api/v1/equipo/miembros/" + b.abg1.id() + "/casos-pendientes").status()).isEqualTo(404);
    }

    @Test
    void elSelectorPuedeFiltrarSoloAbogadosConIdoneidadVigente() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Selector");
        UUID sin = escenario().crearMiembro(b.id, "sinidon", pa.tramites.portal.seguridad.Rol.ABOGADO).id();
        String todos = b.apiAdmin.get("/api/v1/equipo/selector?rol=ABOGADO").body();
        assertThat(todos).contains(sin.toString()).contains(b.abg1.id().toString());
        String idoneos = b.apiAdmin.get("/api/v1/equipo/selector?rol=ABOGADO&idoneos=true").body();
        assertThat(idoneos).doesNotContain(sin.toString()).contains(b.abg1.id().toString()).contains(b.abg2.id().toString());
        assertThat(idoneos).doesNotContain("@");
    }
}
