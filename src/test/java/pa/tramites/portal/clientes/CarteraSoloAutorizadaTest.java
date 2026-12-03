package pa.tramites.portal.clientes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;

/**
 * Caso de seguridad 1 (abogado A abre el cliente de B del MISMO bufete) y HU-004/112/117/129: la cartera se filtra EN
 * SQL por relacion; todo lo ajeno responde 404 uniforme; los roles ven vistas distintas.
 */
@Tag("HU-004")
@Tag("HU-112")
@Tag("HU-117")
@Tag("HU-129")
class CarteraSoloAutorizadaTest extends ApiTestBase {

    private static List<String> nombres(Resp r) {
        List<String> n = new ArrayList<>();
        for (JsonNode i : r.json().path("items")) {
            n.add(i.path("nombres").asText());
        }
        return n;
    }

    @Test
    void cadaAbogadoVeSoloSuCarteraYLoAjenoEs404EnTodasLasOperaciones() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Cartera");
        UUID deA = BufetePrueba.cliente(b.api1, "ClienteDeA", "Uno");
        UUID deB = BufetePrueba.cliente(b.api2, "ClienteDeB", "Dos");

        assertThat(nombres(b.api1.get("/api/v1/clientes"))).containsExactly("ClienteDeA");
        assertThat(nombres(b.api2.get("/api/v1/clientes"))).containsExactly("ClienteDeB");

        // A intenta TODO sobre el cliente de B: siempre 404 (ni 403 ni 200), incluso con acciones de escritura.
        String base = "/api/v1/clientes/" + deB;
        Map<String, Object> cuerpoCliente = BufetePrueba.clienteJson("Hack", "Hack", 2);
        cuerpoCliente.put("revision", 1);
        List<Resp> intentos = List.of(
                b.api1.get(base),
                b.api1.put(base, cuerpoCliente),
                b.api1.put(base + "/ruex", Map.of("ruex", "HACK-1", "revision", 1)),
                b.api1.get(base + "/titularidad"),
                b.api1.post(base + "/archivar", null),
                b.api1.post(base + "/reactivar", null),
                b.api1.get(base + "/delegaciones"),
                b.api1.post(base + "/delegaciones", Map.of("asistenteId", b.asistente.id().toString())),
                b.api1.get(base + "/expedientes"),
                b.api1.post("/api/v1/expedientes", Map.of("clienteId", deB.toString(), "modalidadId", 1)));
        for (Resp r : intentos) {
            assertThat(r.status()).as(r.body()).isEqualTo(404);
            assertThat(r.codigo()).isEqualTo("NO_ENCONTRADO");
        }
        // Un id inexistente responde EXACTAMENTE igual que el ajeno (no distingue inexistente de no autorizado).
        Resp inexistente = b.api1.get("/api/v1/clientes/" + UUID.randomUUID());
        Resp ajeno = b.api1.get(base);
        assertThat(ajeno.status()).isEqualTo(inexistente.status());
        assertThat(ajeno.json().path("detail").asText()).isEqualTo(inexistente.json().path("detail").asText());
        assertThat(ajeno.json().path("codigo").asText()).isEqualTo(inexistente.json().path("codigo").asText());
        // Y los datos de B no cambiaron.
        assertThat(b.api2.get(base).json().path("nombres").asText()).isEqualTo("ClienteDeB");
        assertThat(deA).isNotNull();
    }

    @Test
    void vistasPorRolDiferenciadas() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Vistas");
        UUID id = BufetePrueba.cliente(b.api1, "Vista", "Rol");

        // Administrador: sin acceso por rol a la ficha; ve la cartera minimizada.
        assertThat(b.apiAdmin.get("/api/v1/clientes").status()).isEqualTo(403);
        assertThat(b.apiAdmin.get("/api/v1/clientes/" + id).status()).isEqualTo(404);
        Resp cartera = b.apiAdmin.get("/api/v1/admin/cartera");
        assertThat(cartera.status()).isEqualTo(200);
        assertThat(cartera.json().path("total").asInt()).isEqualTo(1);
        // Auditor: sin cartera ni ficha.
        assertThat(b.apiAuditor.get("/api/v1/clientes").status()).isEqualTo(403);
        assertThat(b.apiAuditor.get("/api/v1/admin/cartera").status()).isEqualTo(403);
        assertThat(b.apiAuditor.get("/api/v1/clientes/" + id).status()).isEqualTo(404);
        // Abogado: no usa la cartera del administrador.
        assertThat(b.api1.get("/api/v1/admin/cartera").status()).isEqualTo(403);
        // Asistente sin delegacion y revisor sin casos: listado vacio, ficha 404.
        for (ApiClient api : new ApiClient[] {b.apiAsistente, b.apiRevisor}) {
            Resp lista = api.get("/api/v1/clientes");
            assertThat(lista.status()).isEqualTo(200);
            assertThat(lista.json().path("total").asInt()).isZero();
            assertThat(api.get("/api/v1/clientes/" + id).status()).isEqualTo(404);
        }
        // Proveedor: sin acceso a datos del bufete.
        assertThat(sesion(escenario().crearProveedor("prv")).get("/api/v1/clientes").status()).isEqualTo(403);
    }

    @Test
    void conDelegacionVigenteElAsistenteVeLaFichaYSinElla404() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Deleg Vista");
        UUID id = BufetePrueba.cliente(b.api1, "Delegada", "Ficha");
        assertThat(b.apiAsistente.get("/api/v1/clientes/" + id).status()).isEqualTo(404);
        assertThat(b.api1.post("/api/v1/clientes/" + id + "/delegaciones",
                Map.of("asistenteId", b.asistente.id().toString())).status()).isEqualTo(201);
        Resp ficha = b.apiAsistente.get("/api/v1/clientes/" + id);
        assertThat(ficha.status()).isEqualTo(200);
        assertThat(ficha.json().path("nivel").asText()).isEqualTo("DELEGADO");
        assertThat(nombres(b.apiAsistente.get("/api/v1/clientes"))).containsExactly("Delegada");
        // Sin permiteEdicion no puede corregir; no ve delegaciones ni puede delegar.
        Map<String, Object> cambio = BufetePrueba.clienteJson("Otro", "Nombre", 2);
        cambio.put("revision", 1);
        assertThat(b.apiAsistente.put("/api/v1/clientes/" + id, cambio).status()).isEqualTo(403);
        assertThat(b.apiAsistente.get("/api/v1/clientes/" + id + "/delegaciones").status()).isEqualTo(403);
        assertThat(b.apiAsistente.post("/api/v1/clientes/" + id + "/delegaciones",
                Map.of("asistenteId", b.asistente.id().toString())).status()).isEqualTo(403);
        assertThat(b.apiAsistente.post("/api/v1/clientes/" + id + "/archivar", null).status()).isEqualTo(403);
    }
}
