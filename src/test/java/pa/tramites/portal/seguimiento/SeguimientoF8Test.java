package pa.tramites.portal.seguimiento;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.Recorrido;

/**
 * Seguimiento SNM (F8) y recorrido piloto Matrimonio de extremo a extremo: crear cliente -> expediente -> poder ->
 * formulario -> adjuntos -> comprobaciones TE -> remitir -> revision independiente -> aprobar -> presentar -> cita ->
 * resolucion -> cierre, sin tocar la BD a mano. Caso 6 (preparar si / actuar no) y maquina de estados.
 */
@Tag("HU-101")
@Tag("HU-109")
class SeguimientoF8Test extends ApiTestBase {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");

    @org.junit.jupiter.api.AfterAll
    static void restaurarConectores() {
        Recorrido.restaurarConectores();
    }

    private BufetePrueba bufete() {
        return new BufetePrueba(this, escenario(), "Bufete SNM");
    }

    private Recorrido aprobado(BufetePrueba b) {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        Recorrido r = Recorrido.matrimonio(this, b, "DEMO-C-1-2", "2025-03-12");
        r.comprobarOk("VER_TE_IDENTIDAD");
        r.comprobarOk("VER_TE_VINCULO");
        r.aprobado();
        return r;
    }

    /**
     * Instante de hace unos segundos. No se usan minutos: la presentacion no puede ser de un dia anterior al de la
     * aprobacion (hora de Panama), y con «hace 30 minutos» la prueba fallaba justo despues de la medianoche.
     */
    private static String hace(int segundos) {
        return OffsetDateTime.now().minusSeconds(segundos).toString();
    }

    private static List<String> tipos(JsonNode linea) {
        List<String> t = new ArrayList<>();
        linea.path("items").forEach(i -> t.add(i.path("tipo").asText()));
        return t;
    }

    @Test
    void recorridoPilotoMatrimonioCompletoDeExtremoAExtremo() {
        BufetePrueba b = bufete();
        Recorrido r = aprobado(b);
        JsonNode detalle = b.api1.get("/api/v1/expedientes/" + r.expediente).json();
        assertThat(detalle.path("fase").asText()).isEqualTo("LISTO_PARA_PRESENTAR");
        assertThat(detalle.path("seguimiento").asText()).isEqualTo("NO_PRESENTADO");
        JsonNode antes = b.api1.get("/api/v1/expedientes/" + r.expediente + "/actuaciones").json();
        assertThat(antes.path("puedeRegistrar").asBoolean()).isTrue();
        assertThat(tipos(antes)).isEmpty();
        assertThat(antes.path("siguientes")).extracting(JsonNode::asText).containsExactly("PRESENTACION");
        assertThat(antes.path("nota").asText()).contains("no envía nada al SNM");

        // Presentacion: referencia real obligatoria; usa el poder vigente sin que el cliente lo indique.
        assertThat(r.actuar("PRESENTACION", hace(30), null, null, null).status()).isEqualTo(422);
        Resp presentada = r.actuar("PRESENTACION", hace(30), null, "SNM-REAL-001", null);
        assertThat(presentada.status()).as(presentada.body()).isEqualTo(201);
        assertThat(presentada.json().path("seguimiento").asText()).isEqualTo("PRESENTADO");
        assertThat(presentada.json().at("/actuacion/representacionId").asText()).isNotBlank();
        assertThat(presentada.json().at("/actuacion/registradaPor/id").asText()).isEqualTo(b.abg1.id().toString());
        // Cita (alimenta la agenda), en tramite, notificacion, resolucion favorable y cierre.
        String cita = OffsetDateTime.now().plusDays(10).withNano(0).toString();
        Resp conCita = r.actuar("CITA", hace(25), cita, null, "Entrevista");
        assertThat(conCita.status()).as(conCita.body()).isEqualTo(201);
        assertThat(conCita.json().path("seguimiento").asText()).as("la cita no cambia el seguimiento").isEqualTo("PRESENTADO");
        JsonNode citas = b.api1.get("/api/v1/agenda/citas").json();
        assertThat(citas.path("total").asInt()).isEqualTo(1);
        assertThat(citas.at("/items/0/tipo").asText()).isEqualTo("CITA");
        assertThat(citas.at("/items/0/fechaHora").asText()).isNotBlank();
        assertThat(citas.at("/items/0/responsable/id").asText()).isEqualTo(b.abg1.id().toString());
        String dia = OffsetDateTime.parse(cita).atZoneSameInstant(PANAMA).toLocalDate().toString();
        JsonNode agenda = b.api1.get("/api/v1/agenda?desde=" + dia + "&hasta=" + dia).json();
        assertThat(agenda.path("items").findValuesAsText("tipo")).contains("CITA");
        assertThat(b.api2.get("/api/v1/agenda/citas").json().path("total").asInt()).as("otro abogado no la ve").isZero();
        assertThat(b.apiRevisor.get("/api/v1/agenda/citas").json().path("total").asInt()).as("el revisor ve el caso asignado").isEqualTo(1);
        assertThat(r.actuar("EN_TRAMITE", hace(20), null, null, null).json().path("seguimiento").asText()).isEqualTo("EN_TRAMITE");
        assertThat(r.actuar("NOTIFICACION", hace(15), null, "NOT-REAL-1", "Resolución notificada").status()).isEqualTo(201);
        Resp favorable = r.actuar("RESOLUCION_FAVORABLE", hace(10), null, "RES-REAL-1", null);
        assertThat(favorable.json().path("seguimiento").asText()).isEqualTo("RESUELTO_FAVORABLE");
        Resp cierre = r.actuar("CIERRE", hace(5), null, null, "Seguimiento cerrado");
        assertThat(cierre.status()).as(cierre.body()).isEqualTo(201);
        assertThat(cierre.json().path("seguimiento").asText()).isEqualTo("CERRADO");
        assertThat(cierre.json().path("cerrado").asBoolean()).isTrue();
        JsonNode fin = b.api1.get("/api/v1/expedientes/" + r.expediente + "/actuaciones").json();
        assertThat(tipos(fin)).containsExactly("PRESENTACION", "CITA", "EN_TRAMITE", "NOTIFICACION", "RESOLUCION_FAVORABLE", "CIERRE");
        assertThat(fin.path("siguientes")).isEmpty();
        assertThat(b.api1.get("/api/v1/agenda/citas").json().path("total").asInt()).as("un caso cerrado sale de la agenda").isZero();
        assertThat(Escenario.contar("select count(*) from portal.expediente where expediente_id = ? and cerrado_en is not null "
                + "and seguimiento = 'CERRADO'", r.expediente)).isEqualTo(1);
        // Cerrado: nada mas se registra.
        assertThat(r.actuar("NOTIFICACION", null, null, "X", null).codigo()).isEqualTo("EXPEDIENTE_CERRADO");
        // La versión presentada conserva su historial de decisiones (revisor independiente, evidencia con huella).
        assertThat(b.api1.get("/api/v1/expedientes/" + r.expediente + "/decisiones").json().size()).isGreaterThanOrEqualTo(4);
    }

    @Test
    void presentarExigePoderVigenteYPrepararNo() {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        BufetePrueba b = bufete();
        // Caso 6: con el poder EN_REVISION se prepara y se remite, pero no se actua.
        Recorrido r = Recorrido.matrimonio(this, b, "DEMO-C-1-2", "2025-03-12", false);
        r.comprobarOk("VER_TE_IDENTIDAD");
        r.comprobarOk("VER_TE_VINCULO");
        r.aprobado();
        Resp sinPoder = r.actuar("PRESENTACION", hace(5), null, "SNM-1", null);
        assertThat(sinPoder.status()).isEqualTo(403);
        assertThat(sinPoder.codigo()).isEqualTo("PODER_NO_VIGENTE");
        assertThat(sinPoder.json().at("/motivos/0/codigo").asText()).isEqualTo("PODER_EN_REVISION");
        assertThat(b.api1.get("/api/v1/expedientes/" + r.expediente + "/actuaciones").json().path("puedeRegistrar").asBoolean()).isFalse();
        // El revisor aprueba el poder: ahora si; luego se revoca y deja de poder actuar.
        Resp dec = b.apiRevisor.post("/api/v1/poderes/" + r.poderId + "/decision", Map.of("decision", "APROBAR", "revision", r.poderRevision));
        assertThat(dec.status()).as(dec.body()).isEqualTo(200);
        r.poderRevision = dec.json().path("revision").asInt();
        assertThat(r.actuar("PRESENTACION", hace(5), null, "SNM-1", null).status()).isEqualTo(201);
        Resp revocado = r.revocarPoder();
        assertThat(revocado.status()).as(revocado.body()).isEqualTo(200);
        Resp revocada = r.actuar("EN_TRAMITE", null, null, null, null);
        assertThat(revocada.status()).isEqualTo(403);
        assertThat(revocada.json().at("/motivos/0/codigo").asText()).isEqualTo("PODER_REVOCADO");
        // Un poder vencido tampoco habilita (la vigencia se calcula por fecha).
        BufetePrueba b2 = bufete();
        Recorrido v = aprobado(b2);
        Escenario.ejecutar("ALTER TABLE portal.representacion DISABLE TRIGGER tg_representacion_a_validar");
        try {
            Escenario.ejecutar("UPDATE portal.representacion SET desde = current_date - 50, hasta = current_date - 1 "
                    + "WHERE representacion_id = ?", v.poderId);
        } finally {
            Escenario.ejecutar("ALTER TABLE portal.representacion ENABLE TRIGGER tg_representacion_a_validar");
        }
        Resp vencido = v.actuar("PRESENTACION", hace(5), null, "SNM-2", null);
        assertThat(vencido.status()).isEqualTo(403);
        assertThat(vencido.json().at("/motivos/0/codigo").asText()).isEqualTo("PODER_VENCIDO");
        assertThat(Escenario.contar("select count(*) from portal.actuacion_snm where expediente_id = ?", v.expediente)).isZero();
    }

    @Test
    void laMaquinaDeEstadosNoSaltaPasosNiDesdeElBorrador() {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        BufetePrueba b = bufete();
        Recorrido borrador = Recorrido.matrimonio(this, b, "DEMO-C-1-2", "2025-03-12");
        // EN_TRAMITE imposible desde BORRADOR; presentar tampoco sin aprobacion.
        Resp enTramite = borrador.actuar("EN_TRAMITE", null, null, null, null);
        assertThat(enTramite.status()).isEqualTo(409);
        assertThat(enTramite.codigo()).isEqualTo("SIN_PRESENTACION");
        Resp noListo = borrador.actuar("PRESENTACION", hace(5), null, "SNM-9", null);
        assertThat(noListo.status()).isEqualTo(409);
        assertThat(noListo.codigo()).isEqualTo("EXPEDIENTE_NO_LISTO");
        // La BD tambien lo impide por SQL directo (trigger de V15).
        AccesoSql.Resultado sql = AccesoSql.ejecutar(b.id, "insert into portal.actuacion_snm (bufete_id, expediente_id, version_id, "
                + "tipo, fecha_efectiva, registrada_por) select e.bufete_id, e.expediente_id, e.version_actual_id, 'EN_TRAMITE', now(), "
                + "e.responsable_id from portal.expediente e where e.expediente_id = ?::uuid", borrador.expediente.toString());
        assertThat(sql.fallo()).isTrue();
        assertThat(sql.mensaje()).contains("SEGUIMIENTO_TRANSICION_INVALIDA");

        Recorrido r = aprobado(b);
        assertThat(r.actuar("RESOLUCION_FAVORABLE", hace(8), null, "R-1", null).codigo()).as("resolucion solo tras presentar")
                .isEqualTo("SIN_PRESENTACION");
        assertThat(r.actuar("CIERRE", hace(8), null, null, null).codigo()).isEqualTo("SIN_PRESENTACION");
        assertThat(r.actuar("PRESENTACION", hace(20), null, "SNM-77", null).status()).isEqualTo(201);
        assertThat(r.actuar("PRESENTACION", hace(19), null, "SNM-78", null).codigo()).isEqualTo("YA_PRESENTADO");
        assertThat(r.actuar("CIERRE", hace(18), null, null, null).codigo()).as("cierre solo tras una resolucion")
                .isEqualTo("CIERRE_SIN_RESOLUCION");
        // Cronologia: no retrocede; no hay fechas futuras; la cita exige su fecha; la notificacion, referencia.
        Resp antigua = r.actuar("EN_TRAMITE", hace(60), null, null, null);
        assertThat(antigua.status()).isEqualTo(409);
        assertThat(antigua.codigo()).isEqualTo("FECHA_FUERA_DE_ORDEN");
        assertThat(r.actuar("EN_TRAMITE", OffsetDateTime.now().plusDays(2).toString(), null, null, null).codigo()).isEqualTo("FECHA_FUTURA");
        assertThat(r.actuar("CITA", hace(10), null, null, null).status()).isEqualTo(422);
        assertThat(r.actuar("NOTIFICACION", hace(10), null, null, null).status()).isEqualTo(422);
        assertThat(r.actuar("EN_TRAMITE", hace(10), null, null, null).status()).isEqualTo(201);
        assertThat(r.actuar("EN_TRAMITE", hace(9), null, null, null).codigo()).isEqualTo("TRANSICION_INVALIDA");
        // Solo el responsable actua; el revisor no, aunque vea el caso; y la revision obsoleta se rechaza.
        Map<String, Object> cuerpo = Map.of("tipo", "NOTIFICACION", "referencia", "N-1", "revision", r.revisionExpediente(b.api1));
        assertThat(b.apiRevisor.enviar("POST", "/api/v1/expedientes/" + r.expediente + "/actuaciones", cuerpo, true,
                Recorrido.con(Recorrido.clave())).status()).isEqualTo(403);
        Resp obsoleta = b.api1.enviar("POST", "/api/v1/expedientes/" + r.expediente + "/actuaciones",
                Map.of("tipo", "NOTIFICACION", "referencia", "N-2", "revision", 1), true, Recorrido.con(Recorrido.clave()));
        assertThat(obsoleta.status()).isEqualTo(409);
        assertThat(obsoleta.codigo()).isEqualTo("CONFLICTO_REVISION");
    }

    @Test
    void unaNotificacionQueExigeSubsanarAbreUnaVersionVinculadaSinTocarLaPresentada() {
        BufetePrueba b = bufete();
        Recorrido r = aprobado(b);
        assertThat(r.actuar("PRESENTACION", hace(30), null, "SNM-55", null).status()).isEqualTo(201);
        // Sin notificacion que lo exija no hay subsanacion.
        int rev = r.revisionExpediente(b.api1);
        String ruta = "/api/v1/expedientes/" + r.expediente + "/subsanacion";
        assertThat(b.api1.enviar("POST", ruta, Map.of("revision", rev), true, Recorrido.con(Recorrido.clave())).codigo())
                .isEqualTo("SUBSANACION_NO_APLICA");
        Map<String, Object> notif = new java.util.LinkedHashMap<>();
        notif.put("tipo", "NOTIFICACION");
        notif.put("fechaEfectiva", hace(20));
        notif.put("referencia", "NOT-77");
        notif.put("requiereSubsanacion", true);
        notif.put("revision", rev);
        Resp n = b.api1.enviar("POST", "/api/v1/expedientes/" + r.expediente + "/actuaciones", notif, true, Recorrido.con(Recorrido.clave()));
        assertThat(n.status()).as(n.body()).isEqualTo(201);
        assertThat(b.api1.get("/api/v1/expedientes/" + r.expediente + "/actuaciones").json().path("subsanacionSolicitada").asBoolean()).isTrue();
        Resp sub = b.api1.enviar("POST", ruta, Map.of("revision", r.revisionExpediente(b.api1)), true, Recorrido.con(Recorrido.clave()));
        assertThat(sub.status()).as(sub.body()).isEqualTo(201);
        assertThat(sub.json().path("origenEstado").asText()).as("la version presentada sigue aprobada").isEqualTo("APROBADA");
        assertThat(sub.json().path("fase").asText()).as("el seguimiento externo no se toca").isEqualTo("LISTO_PARA_PRESENTAR");
        JsonNode detalle = b.api1.get("/api/v1/expedientes/" + r.expediente).json();
        assertThat(detalle.path("seguimiento").asText()).isEqualTo("PRESENTADO");
        assertThat(detalle.at("/versionActual/estado").asText()).isEqualTo("BORRADOR");
        assertThat(b.api1.get("/api/v1/expedientes/" + r.expediente + "/actuaciones").json().path("subsanacionSolicitada").asBoolean()).isFalse();
        assertThat(Escenario.contar("select count(*) from portal.expediente_version where expediente_id = ? and estado = 'APROBADA'",
                r.expediente)).isEqualTo(1);
    }
}
