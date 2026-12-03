package pa.tramites.portal.expedientes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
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

/** HU-026 (registrar vencimiento con motivo), HU-027 (filtrar por vencimiento, incluye el dia) y EXP-11 (agenda inclusiva). */
@Tag("HU-026")
@Tag("HU-027")
class VencimientoIncluyeDiaTest extends ApiTestBase {

    private static List<String> codigos(Resp r) {
        List<String> c = new ArrayList<>();
        for (JsonNode i : r.json().path("items")) {
            c.add(i.path("codigo").asText());
        }
        return c;
    }

    @Test
    void registraLaFechaLimiteConMotivoYRevisionYLaPuedeLimpiar() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Vence");
        UUID cliente = BufetePrueba.cliente(b.api1, "Con", "Plazo");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        String url = "/api/v1/expedientes/" + exp + "/vencimiento";
        LocalDate fecha = BufetePrueba.hoy().plusDays(15);

        Resp r = b.api1.post(url, Map.of("venceEn", fecha.toString(), "motivo", "Cita con el SNM", "revision", 1));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(r.json().path("venceEn").asText()).isEqualTo(fecha.toString());
        assertThat(r.json().path("venceMotivo").asText()).isEqualTo("Cita con el SNM");
        assertThat(r.json().path("vencido").asBoolean()).isFalse();
        assertThat(r.json().path("revision").asInt()).isEqualTo(2);

        // Fecha sin motivo (o motivo sin fecha), fecha pasada y rol sin facultad: rechazados.
        assertThat(b.api1.post(url, Map.of("venceEn", fecha.toString(), "revision", 2)).status()).isEqualTo(422);
        assertThat(b.api1.post(url, Map.of("motivo", "Sin fecha", "revision", 2)).status()).isEqualTo(422);
        Resp pasada = b.api1.post(url, Map.of("venceEn", BufetePrueba.hoy().minusDays(1).toString(), "motivo", "x", "revision", 2));
        assertThat(pasada.status()).isEqualTo(422);
        assertThat(pasada.codigo()).isEqualTo("FECHA_PASADA");
        assertThat(b.apiAdmin.post(url, Map.of("venceEn", fecha.toString(), "motivo", "x", "revision", 2)).status()).isEqualTo(403);
        assertThat(b.api2.post(url, Map.of("venceEn", fecha.toString(), "motivo", "x", "revision", 2)).status()).isEqualTo(404);
        assertThat(b.apiAsistente.post(url, Map.of("venceEn", fecha.toString(), "motivo", "x", "revision", 2)).status()).isEqualTo(403);

        // Limpiar: ambos nulos.
        Resp limpia = b.api1.post(url, Map.of("revision", 2));
        assertThat(limpia.status()).as(limpia.body()).isEqualTo(200);
        assertThat(limpia.json().has("venceEn")).isFalse();
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where objeto_id = ? "
                + "and accion = 'VENCIMIENTO_REGISTRADO'", exp)).isEqualTo(2);
    }

    @Test
    void elFiltroVenceHastaYLaAgendaIncluyenElDiaIndicado() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Vence Dia");
        UUID cliente = BufetePrueba.cliente(b.api1, "Agenda", "Dia");
        UUID eHoy = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        UUID e5 = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.EDUCACION);
        UUID e20 = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.PENSIONADO);
        LocalDate hoy = BufetePrueba.hoy();
        for (Object[] f : new Object[][] {{eHoy, hoy}, {e5, hoy.plusDays(5)}, {e20, hoy.plusDays(20)}}) {
            assertThat(b.api1.post("/api/v1/expedientes/" + f[0] + "/vencimiento",
                    Map.of("venceEn", f[1].toString(), "motivo", "Plazo de prueba", "revision", 1)).status()).isEqualTo(200);
        }
        String c0 = (String) Escenario.escalar("select codigo from portal.expediente where expediente_id = ?", eHoy);
        String c5 = (String) Escenario.escalar("select codigo from portal.expediente where expediente_id = ?", e5);
        String c20 = (String) Escenario.escalar("select codigo from portal.expediente where expediente_id = ?", e20);

        // venceHasta es INCLUSIVO: el dia exacto entra; un dia antes no.
        assertThat(codigos(b.api1.get("/api/v1/expedientes?venceHasta=" + hoy.plusDays(5)))).containsExactlyInAnyOrder(c0, c5);
        assertThat(codigos(b.api1.get("/api/v1/expedientes?venceHasta=" + hoy.plusDays(4)))).containsExactly(c0);
        assertThat(codigos(b.api1.get("/api/v1/expedientes?venceHasta=" + hoy))).containsExactly(c0);
        assertThat(b.api1.get("/api/v1/expedientes?venceHasta=" + hoy.minusDays(1)).json().path("total").asInt()).isZero();
        assertThat(codigos(b.api1.get("/api/v1/expedientes?venceHasta=" + hoy.plusDays(20)))).containsExactlyInAnyOrder(c0, c5, c20);

        // Agenda: rango [desde, hasta] inclusivo en ambos extremos, ordenado por fecha.
        Resp agenda = b.api1.get("/api/v1/agenda?desde=" + hoy.plusDays(5) + "&hasta=" + hoy.plusDays(20));
        assertThat(agenda.json().path("total").asInt()).isEqualTo(2);
        assertThat(agenda.json().path("items").get(0).path("codigo").asText()).isEqualTo(c5);
        assertThat(agenda.json().path("items").get(0).path("tipo").asText()).isEqualTo("VENCIMIENTO");
        assertThat(agenda.json().path("items").get(1).path("codigo").asText()).isEqualTo(c20);
        assertThat(b.api1.get("/api/v1/agenda?desde=" + hoy.plusDays(6) + "&hasta=" + hoy.plusDays(19)).json().path("total").asInt())
                .isZero();
        assertThat(b.api1.get("/api/v1/agenda?desde=" + hoy.plusDays(9) + "&hasta=" + hoy.plusDays(3)).status()).isEqualTo(422);
        // La agenda tambien respeta la cartera: otro abogado no ve nada; las citas (F8) llegan vacias y honestas.
        assertThat(b.api2.get("/api/v1/agenda").json().path("total").asInt()).isZero();
        assertThat(b.api1.get("/api/v1/agenda/citas").json().path("total").asInt()).isZero();
    }

    @Test
    void laBdImponeFechaYMotivoJuntos() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Vence Bd");
        UUID cliente = BufetePrueba.cliente(b.api1, "Bd", "Plazo");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        var r = pa.tramites.portal.testsupport.AccesoSql.ejecutar(b.id,
                "UPDATE portal.expediente SET vence_en = current_date + 3 WHERE expediente_id = ?", exp);
        assertThat(r.fallo()).isTrue();
        assertThat(r.sqlState()).isEqualTo("23514");
    }
}
