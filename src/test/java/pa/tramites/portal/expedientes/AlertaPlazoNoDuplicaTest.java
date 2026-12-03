package pa.tramites.portal.expedientes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pa.tramites.portal.notificaciones.app.AlertaPlazoService;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/** HU-030 y NOT-01..05: alerta de plazo cercano deduplicada, umbral configurable, avisos propios y contadores. */
@Tag("HU-030")
@Tag("HU-130")
class AlertaPlazoNoDuplicaTest extends ApiTestBase {

    @Autowired
    AlertaPlazoService alertas;

    private void vence(BufetePrueba b, UUID exp, LocalDate fecha, int revision) {
        Resp r = b.api1.post("/api/v1/expedientes/" + exp + "/vencimiento",
                Map.of("venceEn", fecha.toString(), "motivo", "Plazo de prueba", "revision", revision));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
    }

    private long avisos(UUID bufete, String tipo) {
        return Escenario.contar("select count(*) from portal.notificacion where bufete_id = ? and tipo = ?", bufete, tipo);
    }

    @Test
    void elJobGeneraAvisosParaResponsableYTitularYNoLosDuplicaAlRepetirse() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Alertas");
        UUID cliente = BufetePrueba.cliente(b.api1, "Alerta", "Cliente");
        UUID ea = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        UUID eb = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.EDUCACION);
        UUID lejos = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.PENSIONADO);
        UUID cerrado = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.SOLVENCIA);
        LocalDate hoy = BufetePrueba.hoy();
        vence(b, ea, hoy.plusDays(3), 1);
        vence(b, eb, hoy.plusDays(3), 1);
        vence(b, lejos, hoy.plusDays(30), 1);
        vence(b, cerrado, hoy.plusDays(2), 1);
        Escenario.ejecutar("UPDATE portal.expediente SET fase = 'LISTO_PARA_PRESENTAR', seguimiento = 'CERRADO', "
                + "cerrado_en = now() WHERE expediente_id = ?", cerrado);
        // eb lo lleva abogado2 (el titular sigue siendo abogado1): ambos deben enterarse.
        assertThat(b.apiAdmin.post("/api/v1/expedientes/" + eb + "/responsable",
                Map.of("responsableId", b.abg2.id().toString(), "motivo", "Reparto", "revision", 2)).status()).isEqualTo(200);

        alertas.generarTodos();
        // ea: responsable = titular = abogado1 (1 aviso). eb: abogado1 (titular) + abogado2 (responsable) = 2.
        assertThat(avisos(b.id, "PLAZO_CERCANO")).isEqualTo(3);
        assertThat(Escenario.contar("select count(*) from portal.notificacion where usuario_id = ? and tipo = 'PLAZO_CERCANO'",
                b.abg2.id())).isEqualTo(1);
        // El lejano y el cerrado no generan aviso.
        assertThat(Escenario.contar("select count(*) from portal.notificacion where ref_id in (?, ?)", lejos, cerrado)).isZero();

        // Repetir el job N veces no duplica.
        assertThat(alertas.generarTodos()).isZero();
        alertas.generarTodos();
        assertThat(avisos(b.id, "PLAZO_CERCANO")).isEqualTo(3);

        // Si la fecha cambia, el evento es otro y avisa de nuevo (una sola vez).
        vence(b, ea, hoy.plusDays(4), 2);
        alertas.generarTodos();
        alertas.generarTodos();
        assertThat(avisos(b.id, "PLAZO_CERCANO")).isEqualTo(4);

        // Umbral configurable (EXP-10): con 30 dias entra el expediente lejano.
        Resp ajuste = b.apiAdmin.get("/api/v1/bufete/ajustes/alertas");
        assertThat(ajuste.json().path("umbralAlertaDias").asInt()).isEqualTo(7);
        assertThat(b.apiAdmin.put("/api/v1/bufete/ajustes/alertas",
                Map.of("umbralAlertaDias", 30, "revision", ajuste.json().path("revision").asInt())).status()).isEqualTo(200);
        alertas.generarTodos();
        assertThat(avisos(b.id, "PLAZO_CERCANO")).isEqualTo(5);
        // Solo el administrador cambia el umbral y debe estar entre 1 y 90.
        assertThat(b.api1.put("/api/v1/bufete/ajustes/alertas", Map.of("umbralAlertaDias", 5, "revision", 1)).status()).isEqualTo(403);
        assertThat(b.apiAdmin.put("/api/v1/bufete/ajustes/alertas", Map.of("umbralAlertaDias", 0, "revision", 9)).status()).isEqualTo(422);
        assertThat(b.apiAdmin.put("/api/v1/bufete/ajustes/alertas", Map.of("umbralAlertaDias", 91, "revision", 9)).status()).isEqualTo(422);
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ? "
                + "and accion = 'ALERTA_PLAZO_GENERADA'", b.id)).isGreaterThanOrEqualTo(3);
    }

    @Test
    void cadaUsuarioVeYMarcaSoloSusAvisosYLosContadoresSeCalculanConPermisos() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Avisos");
        UUID cliente = BufetePrueba.cliente(b.api1, "Avisos", "Cliente");
        UUID e1 = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        UUID e2 = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.PENSIONADO);
        vence(b, e1, BufetePrueba.hoy().plusDays(2), 1);
        vence(b, e2, BufetePrueba.hoy().plusDays(5), 1);
        alertas.generarTodos();

        Resp lista = b.api1.get("/api/v1/notificaciones");
        assertThat(lista.json().path("total").asInt()).isEqualTo(2);
        JsonNode primero = lista.json().path("items").get(0);
        assertThat(primero.path("tipo").asText()).isEqualTo("PLAZO_CERCANO");
        assertThat(primero.path("leida").asBoolean()).isFalse();
        assertThat(primero.path("titulo").asText()).startsWith("Plazo cercano: EXP-");
        assertThat(b.api1.get("/api/v1/notificaciones/contadores").json().path("noLeidas").asInt()).isEqualTo(2);

        // Otro usuario no ve ni puede marcar el aviso ajeno (404 uniforme).
        String id = primero.path("id").asText();
        assertThat(b.api2.get("/api/v1/notificaciones").json().path("total").asInt()).isZero();
        assertThat(b.api2.post("/api/v1/notificaciones/" + id + "/leer", null).status()).isEqualTo(404);
        assertThat(b.api1.post("/api/v1/notificaciones/" + id + "/leer", null).status()).isEqualTo(204);
        assertThat(b.api1.get("/api/v1/notificaciones?soloNoLeidas=true").json().path("total").asInt()).isEqualTo(1);
        assertThat(b.api1.get("/api/v1/notificaciones/contadores").json().path("noLeidas").asInt()).isEqualTo(1);
        Resp todas = b.api1.post("/api/v1/notificaciones/leer-todas", null);
        assertThat(todas.json().path("marcadas").asInt()).isEqualTo(1);
        assertThat(b.api1.get("/api/v1/notificaciones/contadores").json().path("noLeidas").asInt()).isZero();

        // SSE opcional: un evento "contadores" con retry; sin sesion, 401.
        Resp sse = b.api1.enviar("GET", "/api/v1/notificaciones/stream", null, false, Map.of("Accept", "text/event-stream"));
        assertThat(sse.status()).isEqualTo(200);
        assertThat(sse.cabecera("Content-Type")).startsWith("text/event-stream");
        assertThat(sse.body()).contains("retry:").contains("event: contadores").contains("\"noLeidas\":0");
        assertThat(cliente().get("/api/v1/notificaciones/contadores").status()).isEqualTo(401);
        // El proveedor no tiene avisos de bufete.
        assertThat(sesion(escenario().crearProveedor("prv")).get("/api/v1/notificaciones").status()).isEqualTo(404);
    }
}
