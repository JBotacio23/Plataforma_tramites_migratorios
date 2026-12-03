package pa.tramites.portal.reportes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.Recorrido;

/**
 * S9: indicadores (HU-N01 = HU-137..143) y tablero de inicio (HU-130). Ninguna cifra es inventada: sin muestra
 * suficiente el indicador dice "Sin datos suficientes"; todo se calcula solo con datos del bufete de la sesion.
 */
@Tag("HU-130")
@Tag("HU-137")
@Tag("HU-138")
@Tag("HU-139")
@Tag("HU-140")
@Tag("HU-141")
@Tag("HU-142")
@Tag("HU-143")
class ReportesS9Test extends ApiTestBase {

    private static final String R = "/api/v1/reportes";

    @AfterAll
    static void restaurarConectores() {
        Recorrido.restaurarConectores();
    }

    private BufetePrueba bufete(String nombre) {
        return new BufetePrueba(this, escenario(), nombre);
    }

    /** Abre un expediente como abogado 1 y, si {@code minutos != null}, lo remite {@code minutos} despues de abrirlo. */
    private static UUID expediente(BufetePrueba b, Integer minutos) {
        UUID cliente = BufetePrueba.cliente(b.api1, "Ana", "Prueba");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        if (minutos != null) {
            Escenario.ejecutar("INSERT INTO portal.expediente_hito (bufete_id, expediente_id, version_id, tipo, ocurrido_en) "
                    + "SELECT bufete_id, expediente_id, version_id, 'REMISION', ocurrido_en + make_interval(mins => ?) "
                    + "FROM portal.expediente_hito WHERE expediente_id = ? AND tipo = 'APERTURA'", minutos, exp);
        }
        return exp;
    }

    @Test
    void sinDatosLosIndicadoresDicenSinDatosSuficientesYNoInventanCifras() {
        BufetePrueba b = bufete("Bufete S9 vacio");
        JsonNode prep = b.apiAdmin.get(R + "/preparacion").json();
        assertThat(prep.path("muestra").asInt()).isZero();
        assertThat(prep.path("suficiente").asBoolean()).isFalse();
        assertThat(prep.path("medianaMin").isNumber()).as("sin mediana").isFalse();
        assertThat(prep.path("explicacion").asText()).contains("Sin datos suficientes");
        JsonNode sub = b.apiAdmin.get(R + "/subsanaciones").json();
        assertThat(sub.path("casosObservados").asLong()).isZero();
        assertThat(sub.path("porRequisito")).isEmpty();
        JsonNode reu = b.apiAdmin.get(R + "/reutilizacion").json();
        assertThat(reu.path("cargasEvitadas").asLong()).isZero();
        JsonNode disp = b.apiAdmin.get(R + "/disponibilidad-entidades").json();
        assertThat(disp.path("entidades")).hasSize(3);
        disp.path("entidades").forEach(e -> assertThat(e.path("consultas").asLong()).isZero());
        JsonNode comp = b.apiAdmin.get(R + "/comparacion").json();
        assertThat(comp.path("comparable").asBoolean()).isFalse();
        assertThat(comp.path("diferenciaMin").isNumber()).isFalse();
        assertThat(comp.path("aviso").asText()).contains("No atribuye").contains("No hay línea base");
    }

    @Test
    void preparacionCalculaLaMedianaYExplicaCadaExclusionYLaComparacionNoAtribuyeAlSnm() {
        BufetePrueba b = bufete("Bufete S9 preparacion");
        for (int m : new int[] {50, 10, 30, 40, 20}) {
            expediente(b, m);
        }
        UUID sinRemitir = expediente(b, null);
        UUID excluido = expediente(b, 5);
        Escenario.ejecutar("UPDATE portal.expediente_hito SET excluido = true, motivo_exclusion = 'Carga de prueba' "
                + "WHERE expediente_id = ? AND tipo = 'APERTURA'", excluido);

        JsonNode prep = b.apiAuditor.get(R + "/preparacion").json();
        assertThat(prep.path("muestra").asInt()).isEqualTo(5);
        assertThat(prep.path("suficiente").asBoolean()).isTrue();
        assertThat(prep.path("medianaMin").decimalValue()).isEqualByComparingTo("30");
        assertThat(prep.path("minimoMin").decimalValue()).isEqualByComparingTo("10");
        assertThat(prep.path("maximoMin").decimalValue()).isEqualByComparingTo("50");
        assertThat(prep.path("excluidos")).hasSize(2);
        String motivos = prep.path("excluidos").toString();
        assertThat(motivos).contains("Aún no remitido").contains("Carga de prueba");
        String codigoSinRemitir = Escenario.escalar("select codigo from portal.expediente where expediente_id = ?",
                sinRemitir).toString();
        assertThat(motivos).contains(codigoSinRemitir);

        // Linea base: solo el administrador la registra; el auditor la consulta.
        Map<String, Object> lb = Map.of("desde", "2026-01-01", "hasta", "2026-03-31", "muestra", 12,
                "metodo", "Cronometraje manual de 12 expedientes en hoja de cálculo", "tiempoMedianoMin", 60);
        assertThat(b.apiAuditor.post(R + "/linea-base", lb).status()).isEqualTo(403);
        Resp alta = b.apiAdmin.post(R + "/linea-base", lb);
        assertThat(alta.status()).as(alta.body()).isEqualTo(201);
        assertThat(b.apiAuditor.get(R + "/linea-base").json()).hasSize(1);

        JsonNode comp = b.apiAuditor.get(R + "/comparacion").json();
        assertThat(comp.path("comparable").asBoolean()).isTrue();
        assertThat(comp.path("diferenciaMin").decimalValue()).isEqualByComparingTo("-30");
        assertThat(comp.path("variacionPorcentaje").decimalValue()).isEqualByComparingTo("-50");
        assertThat(comp.path("aviso").asText()).contains("No atribuye al portal ninguna reducción del tiempo de decisión del SNM");
    }

    @Test
    void subsanacionesSeparanCasosDeObservacionesYDisponibilidadSeparaLoSimulado() {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        BufetePrueba b = bufete("Bufete S9 subsanaciones");
        Recorrido r = Recorrido.matrimonio(this, b, "DEMO-C-1-2", "2025-03-12");
        r.comprobarOk("VER_TE_IDENTIDAD");
        r.comprobarOk("VER_TE_VINCULO");
        Recorrido.exigir(r.remitir(), 200);
        String adjunto = null;
        for (JsonNode req : b.apiRevisor.get("/api/v1/expedientes/" + r.expediente + "/adjuntos").json().path("requisitos")) {
            if (!req.path("adjunto").isMissingNode()) {
                adjunto = req.at("/adjunto/id").asText();
                break;
            }
        }
        Recorrido.exigir(b.apiRevisor.post("/api/v1/adjuntos/" + adjunto + "/observar", Map.of("motivo", "Ilegible")), 200);
        Recorrido.exigir(b.apiRevisor.enviar("POST", "/api/v1/expedientes/" + r.expediente + "/observar",
                Map.of("motivo", "Falta firma", "revision", r.revisionExpediente(b.apiRevisor)), true,
                Recorrido.con(Recorrido.clave())), 200);

        JsonNode sub = b.apiAdmin.get(R + "/subsanaciones").json();
        assertThat(sub.path("casosObservados").asLong()).as("un solo expediente observado").isEqualTo(1);
        assertThat(sub.path("observacionesTotales").asLong()).isEqualTo(2);
        assertThat(sub.path("porRequisito")).hasSize(2);
        assertThat(sub.path("porRequisito").toString()).contains("Expediente completo");

        JsonNode te = null;
        for (JsonNode e : b.apiAdmin.get(R + "/disponibilidad-entidades").json().path("entidades")) {
            if ("TE".equals(e.path("entidad").asText())) {
                te = e;
            }
        }
        assertThat(te).isNotNull();
        assertThat(te.path("coincide").asLong()).isEqualTo(2);
        assertThat(te.path("simuladas").asLong()).isEqualTo(2);
        assertThat(te.path("reales").asLong()).as("lo simulado no cuenta como disponibilidad real").isZero();
    }

    @Test
    void exportarRespetaElBufeteQuedaRegistradoYNeutralizaFormulas() {
        BufetePrueba a = bufete("Bufete S9 A");
        for (int m : new int[] {10, 20, 30, 40, 50}) {
            expediente(a, m);
        }
        BufetePrueba otro = bufete("Bufete S9 B");
        Resp json = otro.apiAdmin.get(R + "/exportar?tipo=PREPARACION&formato=JSON");
        assertThat(json.status()).isEqualTo(200);
        assertThat(json.json().path("muestra").asInt()).as("no ve los expedientes de otro bufete").isZero();
        assertThat(json.cabecera("Content-Disposition")).contains("attachment").contains("informe-preparacion");

        Resp csv = a.apiAuditor.get(R + "/exportar?tipo=PREPARACION&formato=CSV");
        assertThat(csv.status()).isEqualTo(200);
        assertThat(csv.cabecera("Content-Type")).startsWith("text/csv");
        assertThat(csv.body()).startsWith("desde,hasta,muestra");
        assertThat(csv.body()).contains(",5,5,true,30.00,");

        assertThat(Escenario.contar("select count(*) from portal.exportacion_log where bufete_id = ?", a.id)).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.exportacion_log where bufete_id = ?", otro.id)).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ? and accion = 'INFORME_EXPORTADO'",
                a.id)).isEqualTo(1);
        assertThat(pa.tramites.portal.reportes.app.InformeCsv.celda("=HYPERLINK(\"x\")")).startsWith("\"'=");
        assertThat(pa.tramites.portal.reportes.app.InformeCsv.celda(-5)).isEqualTo("-5");
    }

    @Test
    void indicadoresSoloParaAdministradorYAuditorYTableroSoloCuentaLaCarteraAutorizada() {
        BufetePrueba b = bufete("Bufete S9 permisos");
        assertThat(b.api1.get(R + "/preparacion").status()).isEqualTo(403);
        assertThat(b.apiRevisor.get(R + "/exportar?tipo=SUBSANACIONES").status()).isEqualTo(403);
        assertThat(b.apiAsistente.get(R + "/linea-base").status()).isEqualTo(403);
        assertThat(b.apiAuditor.get(R + "/preparacion").status()).isEqualTo(200);

        expediente(b, null);
        expediente(b, null);
        JsonNode t1 = b.api1.get(R + "/tablero").json();
        assertThat(t1.path("borradores").asLong()).isEqualTo(2);
        assertThat(t1.path("clientesActivos").asLong()).isEqualTo(2);
        assertThat(t1.path("vencidos").asLong()).isZero();
        assertThat(t1.has("umbralDias")).isTrue();
        JsonNode t2 = b.api2.get(R + "/tablero").json();
        assertThat(t2.path("borradores").asLong()).as("el abogado 2 no tiene esos casos en su cartera").isZero();
        assertThat(t2.path("clientesActivos").asLong()).isZero();
    }

    @Test
    void periodoInvalidoSeRechaza() {
        BufetePrueba b = bufete("Bufete S9 periodo");
        Resp invertido = b.apiAdmin.get(R + "/preparacion?desde=2026-05-01&hasta=2026-04-01");
        assertThat(invertido.status()).isEqualTo(422);
        assertThat(invertido.codigo()).isEqualTo("PERIODO_INVALIDO");
        assertThat(b.apiAdmin.get(R + "/preparacion?desde=2024-01-01&hasta=2026-01-01").codigo()).isEqualTo("PERIODO_EXCESIVO");
    }
}
