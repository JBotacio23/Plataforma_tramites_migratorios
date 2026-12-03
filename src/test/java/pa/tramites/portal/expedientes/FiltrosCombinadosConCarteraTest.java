package pa.tramites.portal.expedientes;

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
import pa.tramites.portal.testsupport.Escenario;

/**
 * HU-022 (mis casos), HU-023 (por fase), HU-024 (por seguimiento), HU-025 (por cliente), HU-027 (por vencimiento) y
 * HU-032: los filtros se COMBINAN con la cartera autorizada y el total se calcula despues de permisos y filtros.
 */
@Tag("HU-022")
@Tag("HU-023")
@Tag("HU-024")
@Tag("HU-025")
@Tag("HU-027")
class FiltrosCombinadosConCarteraTest extends ApiTestBase {

    private static List<String> codigos(Resp r) {
        List<String> c = new ArrayList<>();
        for (JsonNode i : r.json().path("items")) {
            c.add(i.path("codigo").asText());
        }
        return c;
    }

    @Test
    void filtrosPorFaseSeguimientoClienteYSoloMiosDentroDeLaCarteraAutorizada() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Filtros");
        UUID c1 = BufetePrueba.cliente(b.api1, "Primera", "Cliente");
        UUID c2 = BufetePrueba.cliente(b.api1, "Segunda", "Cliente");
        UUID cAjeno = BufetePrueba.cliente(b.api2, "Ajena", "Cliente");
        UUID e1 = BufetePrueba.expedienteId(b.api1, c1, BufetePrueba.MATRIMONIO);
        UUID e2 = BufetePrueba.expedienteId(b.api1, c1, BufetePrueba.EDUCACION);
        UUID e3 = BufetePrueba.expedienteId(b.api1, c2, BufetePrueba.PENSIONADO);
        UUID eAjeno = BufetePrueba.expedienteId(b.api2, cAjeno, BufetePrueba.VISA_TURISTA);
        Escenario.ejecutar("UPDATE portal.expediente SET fase = 'EN_REVISION_INTERNA' WHERE expediente_id = ?", e2);
        Escenario.ejecutar("UPDATE portal.expediente SET fase = 'LISTO_PARA_PRESENTAR', seguimiento = 'PRESENTADO' "
                + "WHERE expediente_id = ?", e3);
        String codigoAjeno = (String) Escenario.escalar("select codigo from portal.expediente where expediente_id = ?", eAjeno);

        Resp todos = b.api1.get("/api/v1/expedientes");
        assertThat(todos.json().path("total").asInt()).isEqualTo(3);
        assertThat(codigos(todos)).doesNotContain(codigoAjeno);

        assertThat(b.api1.get("/api/v1/expedientes?fase=BORRADOR").json().path("total").asInt()).isEqualTo(1);
        assertThat(b.api1.get("/api/v1/expedientes?fase=EN_REVISION_INTERNA").json().path("total").asInt()).isEqualTo(1);
        assertThat(b.api1.get("/api/v1/expedientes?seguimiento=PRESENTADO").json().path("total").asInt()).isEqualTo(1);
        assertThat(b.api1.get("/api/v1/expedientes?seguimiento=NO_PRESENTADO").json().path("total").asInt()).isEqualTo(2);
        assertThat(b.api1.get("/api/v1/expedientes?clienteId=" + c1).json().path("total").asInt()).isEqualTo(2);
        // Combinados: fase + seguimiento + cliente.
        assertThat(b.api1.get("/api/v1/expedientes?clienteId=" + c1 + "&fase=EN_REVISION_INTERNA&seguimiento=NO_PRESENTADO")
                .json().path("total").asInt()).isEqualTo(1);
        assertThat(b.api1.get("/api/v1/expedientes?clienteId=" + c2 + "&fase=BORRADOR").json().path("total").asInt()).isZero();
        // Filtrar por el cliente de OTRO abogado no revela nada: lista vacia (igual que un cliente inexistente).
        Resp ajeno = b.api1.get("/api/v1/expedientes?clienteId=" + cAjeno);
        Resp inexistente = b.api1.get("/api/v1/expedientes?clienteId=" + UUID.randomUUID());
        assertThat(ajeno.body()).isEqualTo(inexistente.body());
        assertThat(ajeno.json().path("total").asInt()).isZero();
        // Busqueda por texto: codigo o nombre del cliente, siempre dentro de lo autorizado.
        assertThat(b.api1.get("/api/v1/expedientes?q=Segunda").json().path("total").asInt()).isEqualTo(1);
        assertThat(b.api1.get("/api/v1/expedientes?q=" + codigoAjeno).json().path("total").asInt()).isZero();

        // Solo mios: el responsable de e3 pasa a ser abogado2 -> abogado1 sigue viendolo (es titular) pero no es "suyo".
        b.apiAdmin.post("/api/v1/expedientes/" + e3 + "/responsable",
                Map.of("responsableId", b.abg2.id().toString(), "motivo", "Reparto", "revision", 1));
        assertThat(b.api1.get("/api/v1/expedientes").json().path("total").asInt()).isEqualTo(3);
        assertThat(b.api1.get("/api/v1/expedientes?soloMios=true").json().path("total").asInt()).isEqualTo(2);
        assertThat(codigos(b.api2.get("/api/v1/expedientes?soloMios=true"))).containsExactlyInAnyOrder(
                codigoAjeno, (String) Escenario.escalar("select codigo from portal.expediente where expediente_id = ?", e3));
        assertThat(e1).isNotNull();
    }

    @Test
    void paginacionOrdenYParametrosInvalidos() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Filtros Paginas");
        UUID c = BufetePrueba.cliente(b.api1, "Pagina", "Cliente");
        for (int i = 0; i < 5; i++) {
            BufetePrueba.expedienteId(b.api1, c, BufetePrueba.PENSIONADO);
        }
        BufetePrueba.cliente(b.api2, "Otro", "Abogado");
        Resp p = b.api1.get("/api/v1/expedientes?size=2&page=1&sort=CODIGO");
        assertThat(p.json().path("total").asInt()).isEqualTo(5);
        assertThat(p.json().path("items")).hasSize(2);
        List<String> codigos = codigos(b.api1.get("/api/v1/expedientes?size=100&sort=CODIGO"));
        assertThat(codigos).isSorted();
        assertThat(b.api1.get("/api/v1/expedientes?fase=INVENTADA").status()).isEqualTo(400);
        assertThat(b.api1.get("/api/v1/expedientes?sort=password").status()).isEqualTo(400);
        assertThat(b.api1.get("/api/v1/expedientes?venceHasta=manana").status()).isEqualTo(400);
        assertThat(b.api1.get("/api/v1/expedientes?q=%27%3B%20DROP%20TABLE%20portal.expediente%3B--").json().path("total").asInt())
                .isZero();
        assertThat(Escenario.contar("select count(*) from portal.expediente where bufete_id = ?", b.id)).isEqualTo(5);
    }

    @Test
    void cadaRolSoloVeLoQueSuRelacionPermite() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Filtros Roles");
        UUID c = BufetePrueba.cliente(b.api1, "Roles", "Cliente");
        UUID e = BufetePrueba.expedienteId(b.api1, c, BufetePrueba.MATRIMONIO);
        // Administrador y auditor: sin acceso por rol a los expedientes (usan vistas minimizadas).
        assertThat(b.apiAdmin.get("/api/v1/expedientes").status()).isEqualTo(403);
        assertThat(b.apiAuditor.get("/api/v1/expedientes").status()).isEqualTo(403);
        assertThat(b.apiAdmin.get("/api/v1/expedientes/" + e).status()).isEqualTo(404);
        assertThat(b.apiAdmin.get("/api/v1/admin/expedientes").json().path("total").asInt()).isEqualTo(1);
        // Otro abogado: ve su cartera (vacia), no el caso.
        assertThat(b.api2.get("/api/v1/expedientes").json().path("total").asInt()).isZero();
        assertThat(b.api2.get("/api/v1/expedientes/" + e).status()).isEqualTo(404);
        // Revisor aun sin asignar: nada. Asistente sin delegacion: nada.
        assertThat(b.apiRevisor.get("/api/v1/expedientes").json().path("total").asInt()).isZero();
        assertThat(b.apiAsistente.get("/api/v1/expedientes").json().path("total").asInt()).isZero();
        assertThat(b.api1.get("/api/v1/expedientes?soloMios=true&fase=BORRADOR&clienteId=" + c).json().path("total").asInt())
                .isEqualTo(1);
    }
}
