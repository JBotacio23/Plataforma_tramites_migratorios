package pa.tramites.portal.expedientes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/** HU-028: vencidos por la fecha actual (zona America/Panama); los cerrados quedan excluidos; hoy aun no es vencido. */
@Tag("HU-028")
class VencidosExcluyeCerradosTest extends ApiTestBase {

    private static List<String> codigos(Resp r) {
        List<String> c = new ArrayList<>();
        for (JsonNode i : r.json().path("items")) {
            c.add(i.path("codigo").asText());
        }
        return c;
    }

    private String codigo(UUID exp) {
        return (String) Escenario.escalar("select codigo from portal.expediente where expediente_id = ?", exp);
    }

    @Test
    void listaSoloLosVencidosNoCerradosYMarcaElIndicadorVencido() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Vencidos");
        UUID c = BufetePrueba.cliente(b.api1, "Vencidos", "Cliente");
        UUID ayer = BufetePrueba.expedienteId(b.api1, c, BufetePrueba.MATRIMONIO);
        UUID hoy = BufetePrueba.expedienteId(b.api1, c, BufetePrueba.EDUCACION);
        UUID manana = BufetePrueba.expedienteId(b.api1, c, BufetePrueba.PENSIONADO);
        UUID cerrado = BufetePrueba.expedienteId(b.api1, c, BufetePrueba.SOLVENCIA);
        UUID sinFecha = BufetePrueba.expedienteId(b.api1, c, BufetePrueba.VISA_TURISTA);
        // Fechas pasadas no se pueden registrar por la API: se simulan por el paso del tiempo con el dueno de la BD.
        Escenario.ejecutar("UPDATE portal.expediente SET vence_en = (now() AT TIME ZONE 'America/Panama')::date - 1, "
                + "vence_motivo = 'Ayer' WHERE expediente_id = ?", ayer);
        Escenario.ejecutar("UPDATE portal.expediente SET vence_en = (now() AT TIME ZONE 'America/Panama')::date, "
                + "vence_motivo = 'Hoy' WHERE expediente_id = ?", hoy);
        Escenario.ejecutar("UPDATE portal.expediente SET vence_en = (now() AT TIME ZONE 'America/Panama')::date + 1, "
                + "vence_motivo = 'Manana' WHERE expediente_id = ?", manana);
        Escenario.ejecutar("UPDATE portal.expediente SET vence_en = (now() AT TIME ZONE 'America/Panama')::date - 10, "
                + "vence_motivo = 'Cerrado', fase = 'LISTO_PARA_PRESENTAR', seguimiento = 'CERRADO', cerrado_en = now() "
                + "WHERE expediente_id = ?", cerrado);

        Resp r = b.api1.get("/api/v1/expedientes/vencidos");
        assertThat(r.status()).isEqualTo(200);
        assertThat(codigos(r)).containsExactly(codigo(ayer));
        assertThat(r.json().path("items").get(0).path("vencido").asBoolean()).isTrue();
        assertThat(r.json().path("total").asInt()).isEqualTo(1);
        // El cerrado no figura como vencido; el que vence hoy todavia no lo esta; el de manana tampoco.
        assertThat(b.api1.get("/api/v1/expedientes/" + hoy).json().path("vencido").asBoolean()).isFalse();
        assertThat(b.api1.get("/api/v1/expedientes/" + cerrado).json().path("vencido").asBoolean()).isFalse();
        assertThat(b.api1.get("/api/v1/expedientes/" + sinFecha).json().path("vencido").asBoolean()).isFalse();
        // El contador de la campana usa la misma regla y los mismos permisos.
        assertThat(b.api1.get("/api/v1/notificaciones/contadores").json().path("vencidos").asInt()).isEqualTo(1);
        assertThat(b.api2.get("/api/v1/notificaciones/contadores").json().path("vencidos").asInt()).isZero();
        assertThat(b.api2.get("/api/v1/expedientes/vencidos").json().path("total").asInt()).isZero();
        // La lista general marca vencido solo al que corresponde.
        Resp todos = b.api1.get("/api/v1/expedientes?size=100");
        long marcados = 0;
        for (JsonNode i : todos.json().path("items")) {
            marcados += i.path("vencido").asBoolean() ? 1 : 0;
        }
        assertThat(marcados).isEqualTo(1);
    }

    @Test
    void administradorYAuditorUsanSusVistasYNoLaListaDeVencidos() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Vencidos Roles");
        assertThat(b.apiAdmin.get("/api/v1/expedientes/vencidos").status()).isEqualTo(403);
        assertThat(b.apiAuditor.get("/api/v1/expedientes/vencidos").status()).isEqualTo(403);
        assertThat(b.apiAsistente.get("/api/v1/expedientes/vencidos").json().path("total").asInt()).isZero();
    }
}
