package pa.tramites.portal.revision;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.FormularioPrueba;
import pa.tramites.portal.testsupport.Recorrido;

/**
 * Reglas criticas de la revision (F8): remitir congela, el revisor es independiente (caso 5, API cruda), el preflight
 * bloquea cada causa (D06, G-22), la subsanacion enlaza su origen y un doble envio no duplica efectos.
 */
@Tag("HU-092")
@Tag("HU-096")
@Tag("HU-097")
class RevisionF8Test extends ApiTestBase {

    private static final String IDENTIDAD = "VER_TE_IDENTIDAD";
    private static final String VINCULO = "VER_TE_VINCULO";
    private static final String FECHA_PAR = "2025-03-12";

    @org.junit.jupiter.api.AfterAll
    static void restaurarConectores() {
        Recorrido.restaurarConectores();
    }

    private BufetePrueba bufete() {
        return new BufetePrueba(this, escenario(), "Bufete F8");
    }

    /** Caso con las dos comprobaciones Coincide (simuladas), listo para remitir. */
    private Recorrido listo(BufetePrueba b) {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        Recorrido r = Recorrido.matrimonio(this, b, "DEMO-C-1-2", FECHA_PAR);
        r.comprobarOk(IDENTIDAD);
        r.comprobarOk(VINCULO);
        return r;
    }

    private static List<String> codigos(JsonNode lista) {
        List<String> c = new ArrayList<>();
        lista.forEach(n -> c.add(n.path("codigo").asText()));
        return c;
    }

    private static JsonNode preflight(Recorrido r) {
        Resp p = r.b.apiRevisor.get("/api/v1/expedientes/" + r.expediente + "/preflight-aprobacion");
        assertThat(p.status()).as(p.body()).isEqualTo(200);
        return p.json();
    }

    // ===== remitir =====

    @Test
    void remitirCongelaElContenidoYNoPermiteEditarNiRetirar() {
        Recorrido r = listo(bufete());
        int revisionVersion = FormularioPrueba.revision(r.b.api1, r.expediente);
        // Sin revisor asignado no se remite.
        Resp sinRevisor = r.b.api1.enviar("POST", "/api/v1/expedientes/" + r.expediente + "/remitir",
                Map.of("revision", revisionVersion), true, Recorrido.con(Recorrido.clave()));
        assertThat(sinRevisor.codigo()).isEqualTo("REVISOR_NO_ASIGNADO");
        Resp ok = r.remitir();
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(ok.json().path("estado").asText()).isEqualTo("REMITIDA");
        assertThat(ok.json().path("fase").asText()).isEqualTo("EN_REVISION_INTERNA");
        String hash = ok.json().path("contenidoHash").asText();
        assertThat(hash).hasSize(64);
        assertThat(Escenario.contar("select count(*) from portal.expediente_version where expediente_id = ? and estado = 'REMITIDA' "
                + "and encode(contenido_hash, 'hex') = ?", r.expediente, hash)).isEqualTo(1);
        // Congelado: el formulario, los adjuntos y la BD rechazan cambios; no se comunica nada al SNM.
        Resp edicion = FormularioPrueba.guardar(r.b.api1, r.expediente, FormularioPrueba.matrimonio(),
                FormularioPrueba.revision(r.b.api1, r.expediente));
        assertThat(edicion.status()).isEqualTo(409);
        assertThat(edicion.codigo()).isEqualTo("VERSION_NO_EDITABLE");
        UUID adjunto = UUID.fromString(r.b.api1.get("/api/v1/expedientes/" + r.expediente + "/adjuntos").json()
                .at("/requisitos/0/adjunto/id").asText());
        assertThat(r.b.api1.delete("/api/v1/adjuntos/" + adjunto).codigo()).isEqualTo("RETIRO_VERSION_REMITIDA");
        AccesoSql.Resultado malo = AccesoSql.ejecutar(r.b.id, "update portal.expediente_version set datos = '{}'::jsonb "
                + "where expediente_id = ?::uuid", r.expediente.toString());
        assertThat(malo.fallo()).isTrue();
        assertThat(malo.mensaje()).contains("VERSION_INMUTABLE");
        assertThat(r.comprobar("VER_TE_IDENTIDAD").status()).as("tampoco se comprueba una version remitida").isEqualTo(409);
        // El revisor la ve en su bandeja; el responsable (que no es el revisor) no tiene bandeja.
        JsonNode bandeja = r.b.apiRevisor.get("/api/v1/revision/bandeja").json();
        assertThat(bandeja.path("total").asInt()).isEqualTo(1);
        assertThat(bandeja.at("/items/0/documentosPendientes").asInt()).isEqualTo(3);
        assertThat(r.b.api1.get("/api/v1/revision/bandeja").status()).isEqualTo(403);
    }

    @Test
    void dobleEnvioConLaMismaClaveNoDuplicaEfectosYLaRevisionObsoletaSeRechaza() {
        Recorrido r = listo(bufete());
        r.asignarRevisor();
        int revision = FormularioPrueba.revision(r.b.api1, r.expediente);
        String clave = Recorrido.clave();
        Map<String, Object> cuerpo = Map.of("revision", revision);
        String ruta = "/api/v1/expedientes/" + r.expediente + "/remitir";
        Resp primera = r.b.api1.enviar("POST", ruta, cuerpo, true, Recorrido.con(clave));
        Resp segunda = r.b.api1.enviar("POST", ruta, cuerpo, true, Recorrido.con(clave));
        assertThat(primera.status()).isEqualTo(200);
        assertThat(segunda.status()).isEqualTo(200);
        assertThat(segunda.cabecera("Idempotent-Replay")).isEqualTo("true");
        assertThat(segunda.json().path("contenidoHash").asText()).isEqualTo(primera.json().path("contenidoHash").asText());
        assertThat(Escenario.contar("select count(*) from portal.expediente_hito where expediente_id = ? and tipo = 'REMISION'",
                r.expediente)).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.notificacion where usuario_id = ? and tipo = 'REVISION_SOLICITADA' "
                + "and ref_id = ?", r.b.revisor.id(), r.expediente)).isEqualTo(1);
        // Otra clave con la revision ya vencida: no remite de nuevo.
        Resp otra = r.b.api1.enviar("POST", ruta, cuerpo, true, Recorrido.con(Recorrido.clave()));
        assertThat(otra.status()).isEqualTo(409);
        assertThat(otra.codigo()).isIn("CONFLICTO_REVISION", "VERSION_NO_EDITABLE");
        // Sin Idempotency-Key no se acepta.
        Resp sin = r.b.apiRevisor.post("/api/v1/expedientes/" + r.expediente + "/aprobar", Map.of("revision", 1));
        assertThat(sin.status()).isEqualTo(400);
        assertThat(sin.codigo()).isEqualTo("IDEMPOTENCIA_REQUERIDA");
    }

    // ===== independencia (caso 5) =====

    @Test
    void autoaprobacionConPeticionHttpCrudaEsRechazadaPorElServidorYLaBaseDeDatos() {
        Recorrido r = listo(bufete());
        Recorrido.exigir(r.remitir(), 200);
        r.aceptarTodo();
        int rev = r.revisionExpediente(r.b.api1);
        Map<String, Object> cuerpo = Map.of("revision", rev);
        String ruta = "/api/v1/expedientes/" + r.expediente + "/aprobar";
        // El responsable (que ademas es abogado) intenta aprobar su propio caso.
        Resp propio = r.b.api1.enviar("POST", ruta, cuerpo, true, Recorrido.con(Recorrido.clave()));
        assertThat(propio.status()).isEqualTo(403);
        assertThat(propio.codigo()).isEqualTo("AUTOAPROBACION_PROHIBIDA");
        // Tampoco acepta ni observa documentos.
        String adjunto = r.b.api1.get("/api/v1/expedientes/" + r.expediente + "/adjuntos").json().at("/requisitos/0/adjunto/id").asText();
        assertThat(r.b.api1.post("/api/v1/adjuntos/" + adjunto + "/aceptar", Map.of()).codigo()).isEqualTo("AUTOAPROBACION_PROHIBIDA");
        assertThat(r.b.api1.post("/api/v1/expedientes/" + r.expediente + "/observar", Map.of("motivo", "x", "revision", rev)).status())
                .isEqualTo(400);   // sin Idempotency-Key
        // Un tercero sin relacion con el caso: 404 uniforme; el administrador no concede acceso por rol.
        assertThat(r.b.api2.enviar("POST", ruta, cuerpo, true, Recorrido.con(Recorrido.clave())).status()).isEqualTo(404);
        assertThat(r.b.apiAdmin.enviar("POST", ruta, cuerpo, true, Recorrido.con(Recorrido.clave())).status()).isEqualTo(404);
        // Otro revisor del bufete que NO es el asignado no ve el caso.
        var otroRevisor = escenario().crearMiembro(r.b.id, "rev2", Rol.ABOGADO, Rol.REVISOR);
        ApiClient apiOtro = sesion(otroRevisor);
        assertThat(apiOtro.enviar("POST", ruta, cuerpo, true, Recorrido.con(Recorrido.clave())).status()).isEqualTo(404);
        // Si el revisor asignado fuera ademas preparador de la version (dato corrupto), el servidor igual lo rechaza.
        Escenario.ejecutar("insert into portal.expediente_version_preparador (bufete_id, version_id, usuario_id) "
                + "select bufete_id, version_actual_id, ? from portal.expediente where expediente_id = ?", r.b.revisor.id(), r.expediente);
        Resp preparador = r.b.apiRevisor.enviar("POST", ruta, cuerpo, true, Recorrido.con(Recorrido.clave()));
        assertThat(preparador.status()).isEqualTo(403);
        assertThat(preparador.codigo()).isEqualTo("AUTOAPROBACION_PROHIBIDA");
        // La BD tambien lo impide (D05): una decision del responsable, o del preparador, no se inserta ni por SQL.
        AccesoSql.Resultado sql = AccesoSql.ejecutar(r.b.id, "insert into portal.decision_revision (bufete_id, expediente_id, "
                + "version_id, tipo, revisor_id, evidencia_hash) select e.bufete_id, e.expediente_id, e.version_actual_id, "
                + "'APROBAR_EXPEDIENTE', e.responsable_id, decode(repeat('ab', 32), 'hex') from portal.expediente e "
                + "where e.expediente_id = ?::uuid", r.expediente.toString());
        assertThat(sql.fallo()).isTrue();
        assertThat(sql.mensaje()).contains("AUTOAPROBACION_PROHIBIDA");
        AccesoSql.Resultado sqlPrep = AccesoSql.ejecutar(r.b.id, "insert into portal.decision_revision (bufete_id, expediente_id, "
                + "version_id, tipo, revisor_id, evidencia_hash) select e.bufete_id, e.expediente_id, e.version_actual_id, "
                + "'APROBAR_EXPEDIENTE', e.revisor_id, decode(repeat('ab', 32), 'hex') from portal.expediente e "
                + "where e.expediente_id = ?::uuid", r.expediente.toString());
        assertThat(sqlPrep.mensaje()).contains("AUTOAPROBACION_PROHIBIDA");
        assertThat(Escenario.contar("select count(*) from portal.decision_revision where expediente_id = ? "
                + "and tipo = 'APROBAR_EXPEDIENTE'", r.expediente)).isZero();
    }

    // ===== preflight =====

    private void forzar(String consulta, String estado, Boolean coincide, String validaHasta) {
        Escenario.ejecutar("ALTER TABLE portal.consulta_externa DISABLE TRIGGER tg_consulta_a_validar");
        try {
            Escenario.ejecutar("UPDATE portal.consulta_externa SET estado = ?, coincide = CAST(? AS boolean), "
                    + "invalidada_en = CASE WHEN ? = 'INVALIDADA' THEN now() ELSE NULL END, "
                    + "valida_hasta = CAST(? AS date) WHERE consulta_id = ?::uuid", estado, coincide, estado, validaHasta, consulta);
        } finally {
            Escenario.ejecutar("ALTER TABLE portal.consulta_externa ENABLE TRIGGER tg_consulta_a_validar");
        }
    }

    private String consultaDe(Recorrido r, String codigo) {
        for (JsonNode req : r.b.api1.get("/api/v1/expedientes/" + r.expediente + "/verificaciones").json().path("requisitos")) {
            if (codigo.equals(req.path("codigo").asText())) {
                return req.at("/consulta/id").asText();
            }
        }
        throw new IllegalStateException(codigo);
    }

    @Test
    void elPreflightBloqueaCadaCausaYAprobarDevuelveLaListaDeBloqueos() {
        Recorrido r = listo(bufete());
        Recorrido.exigir(r.remitir(), 200);
        JsonNode pendientes = preflight(r);
        assertThat(pendientes.path("puedeAprobar").asBoolean()).isFalse();
        assertThat(codigos(pendientes.path("bloqueos"))).containsOnly("DOCUMENTO_PENDIENTE");
        r.aceptarTodo();
        JsonNode limpio = preflight(r);
        assertThat(limpio.path("bloqueos")).isEmpty();
        assertThat(limpio.path("puedeAprobar").asBoolean()).isTrue();
        assertThat(codigos(limpio.path("advertencias"))).contains("VERIFICACION_SIMULADA");
        assertThat(limpio.at("/independencia/cumple").asBoolean()).isTrue();

        String id = consultaDe(r, IDENTIDAD);
        Object[][] casos = {
            {"NO_COINCIDE", Boolean.FALSE, "VERIFICACION_NEGATIVA"}, {"DESCONOCIDO", null, "VERIFICACION_DESCONOCIDA"},
            {"SIN_CONEXION", null, "VERIFICACION_SIN_CONEXION"}, {"PENDIENTE", null, "VERIFICACION_PENDIENTE"},
            {"CADUCADA", null, "VERIFICACION_CADUCADA"}, {"INVALIDADA", null, "VERIFICACION_INVALIDADA"}};
        for (Object[] c : casos) {
            forzar(id, (String) c[0], (Boolean) c[1], null);
            assertThat(codigos(preflight(r).path("bloqueos"))).as((String) c[0]).containsExactly((String) c[2]);
        }
        Resp bloqueada = r.aprobar();
        assertThat(bloqueada.status()).isEqualTo(409);
        assertThat(bloqueada.codigo()).isEqualTo("APROBACION_BLOQUEADA");
        assertThat(codigos(bloqueada.json().path("bloqueos"))).containsExactly("VERIFICACION_INVALIDADA");
        // COINCIDE con la vigencia ya vencida -> caducada.
        forzar(id, "COINCIDE", Boolean.TRUE, "2020-01-01");
        assertThat(codigos(preflight(r).path("bloqueos"))).containsExactly("VERIFICACION_CADUCADA");
        // Documento vencido aunque ya estuviera aceptado (HU-068).
        forzar(id, "COINCIDE", Boolean.TRUE, null);
        String documento = r.b.apiRevisor.get("/api/v1/expedientes/" + r.expediente + "/adjuntos").json()
                .at("/requisitos/0/adjunto/documentoId").asText();
        Escenario.ejecutar("UPDATE portal.documento SET vence_en = current_date - 5 WHERE documento_id = ?::uuid", documento);
        assertThat(codigos(preflight(r).path("bloqueos"))).containsExactly("DOCUMENTO_VENCIDO");
        Escenario.ejecutar("UPDATE portal.documento SET vence_en = current_date + 400 WHERE documento_id = ?::uuid", documento);
        // G-22: SIMULADO no habilita aprobar en un bufete de PRODUCCION; en DEMOSTRACION si, rotulado.
        Escenario.ejecutar("UPDATE portal.bufete SET modo = 'PRODUCCION' WHERE bufete_id = ?", r.b.id);
        JsonNode produccion = preflight(r);
        assertThat(codigos(produccion.path("bloqueos"))).containsOnly("VERIFICACION_SIMULADA_EN_PRODUCCION");
        assertThat(r.aprobar().status()).isEqualTo(409);
        Escenario.ejecutar("UPDATE portal.bufete SET modo = 'DEMOSTRACION' WHERE bufete_id = ?", r.b.id);
        Resp aprobada = r.aprobar();
        assertThat(aprobada.status()).as(aprobada.body()).isEqualTo(200);
        assertThat(aprobada.json().path("fase").asText()).isEqualTo("LISTO_PARA_PRESENTAR");
        assertThat(aprobada.json().path("versionEstado").asText()).isEqualTo("APROBADA");
        assertThat(aprobada.json().path("aprobacionDemostracion").asBoolean()).as("aprobacion con SIMULADO rotulada").isTrue();
        // La decision cita la huella del contenido congelado (HU-099).
        JsonNode decisiones = r.b.api1.get("/api/v1/expedientes/" + r.expediente + "/decisiones").json();
        JsonNode aprobacion = decisiones.get(0);
        assertThat(aprobacion.path("tipo").asText()).isEqualTo("APROBAR_EXPEDIENTE");
        assertThat(aprobacion.path("evidenciaHash").asText()).isEqualTo(aprobada.json().path("contenidoHash").asText());
        assertThat(aprobacion.at("/revisor/id").asText()).isEqualTo(r.b.revisor.id().toString());
    }

    @Test
    void aprobarConUnaComprobacionNegativaOFaltanteNoPasa() {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        BufetePrueba b = bufete();
        Recorrido r = Recorrido.matrimonio(this, b, "DEMO-C-1-1", "2025-02-12");   // identidad impar: No coincide
        r.comprobarOk(IDENTIDAD);
        r.comprobarOk(VINCULO);
        Recorrido.exigir(r.remitir(), 200);   // una respuesta definitiva negativa SI permite remitir...
        r.aceptarTodo();
        JsonNode pf = preflight(r);
        assertThat(codigos(pf.path("bloqueos"))).containsExactly("VERIFICACION_NEGATIVA");   // ...pero no aprobar
        assertThat(r.aprobar().status()).isEqualTo(409);
    }

    // ===== observar y subsanar =====

    @Test
    void observarExigeMotivoYLaSubsanacionEnlazaConSuOrigenSinPerderlo() {
        Recorrido r = listo(bufete());
        Recorrido.exigir(r.remitir(), 200);
        String hashV1 = Escenario.escalar("select encode(contenido_hash, 'hex') from portal.expediente_version "
                + "where expediente_id = ?::uuid and numero = 1", r.expediente.toString()).toString();
        JsonNode adj = r.b.apiRevisor.get("/api/v1/expedientes/" + r.expediente + "/adjuntos").json().path("requisitos");
        String antecedentes = null;
        for (JsonNode req : adj) {
            if ("DOC_ANTECEDENTES".equals(req.path("codigo").asText())) {
                antecedentes = req.at("/adjunto/id").asText();
            } else if (!req.path("adjunto").isMissingNode()) {
                Recorrido.exigir(r.b.apiRevisor.post("/api/v1/adjuntos/" + req.at("/adjunto/id").asText() + "/aceptar", Map.of()), 200);
            }
        }
        Resp sinMotivo = r.b.apiRevisor.post("/api/v1/adjuntos/" + antecedentes + "/observar", Map.of("motivo", " "));
        assertThat(sinMotivo.status()).isEqualTo(422);
        assertThat(sinMotivo.codigo()).isEqualTo("MOTIVO_REQUERIDO");
        Resp obs = r.b.apiRevisor.post("/api/v1/adjuntos/" + antecedentes + "/observar", Map.of("motivo", "Ilegible"));
        assertThat(obs.status()).as(obs.body()).isEqualTo(200);
        assertThat(obs.json().path("estadoAdjunto").asText()).isEqualTo("OBSERVADO");
        assertThat(obs.json().path("estadoRequisito").asText()).isEqualTo("OBSERVADO");
        // Con un documento observado no se aprueba; se observa el expediente.
        assertThat(codigos(preflight(r).path("bloqueos"))).containsExactly("DOCUMENTO_OBSERVADO");
        int rev = r.revisionExpediente(r.b.apiRevisor);
        String ruta = "/api/v1/expedientes/" + r.expediente + "/observar";
        assertThat(r.b.apiRevisor.enviar("POST", ruta, Map.of("motivo", "", "revision", rev), true, Recorrido.con(Recorrido.clave()))
                .codigo()).isEqualTo("MOTIVO_REQUERIDO");
        Resp observado = r.b.apiRevisor.enviar("POST", ruta, Map.of("motivo", "Reemplace los antecedentes", "revision", rev), true,
                Recorrido.con(Recorrido.clave()));
        assertThat(observado.status()).as(observado.body()).isEqualTo(200);
        assertThat(observado.json().path("fase").asText()).isEqualTo("REQUIERE_SUBSANACION");
        assertThat(observado.json().path("versionEstado").asText()).isEqualTo("OBSERVADA");
        // El responsable abre la subsanacion: NUEVA version BORRADOR enlazada; la observada queda SUPERADA e intacta.
        int revResp = r.revisionExpediente(r.b.api1);
        String clave = Recorrido.clave();
        String rutaSub = "/api/v1/expedientes/" + r.expediente + "/subsanacion";
        Resp sub = r.b.api1.enviar("POST", rutaSub, Map.of("revision", revResp), true, Recorrido.con(clave));
        assertThat(sub.status()).as(sub.body()).isEqualTo(201);
        assertThat(sub.json().path("numero").asInt()).isEqualTo(2);
        assertThat(sub.json().path("estado").asText()).isEqualTo("BORRADOR");
        assertThat(sub.json().path("origenNumero").asInt()).isEqualTo(1);
        assertThat(sub.json().path("origenEstado").asText()).isEqualTo("SUPERADA");
        assertThat(sub.json().path("fase").asText()).isEqualTo("BORRADOR");
        assertThat(sub.json().path("adjuntosCopiados").asInt()).as("solo lo aceptado; lo observado se vuelve a cargar").isEqualTo(2);
        assertThat(sub.json().path("comprobacionesCopiadas").asInt()).isEqualTo(2);
        assertThat(Escenario.contar("select count(*) from portal.expediente_version where expediente_id = ? and origen_version_id is not null",
                r.expediente)).isEqualTo(1);
        assertThat(Escenario.escalar("select encode(contenido_hash, 'hex') from portal.expediente_version "
                + "where expediente_id = ?::uuid and numero = 1", r.expediente.toString())).isEqualTo(hashV1);
        // Mismo reintento = misma respuesta; otra clave: ya no aplica.
        assertThat(r.b.api1.enviar("POST", rutaSub, Map.of("revision", revResp), true, Recorrido.con(clave))
                .cabecera("Idempotent-Replay")).isEqualTo("true");
        assertThat(r.b.api1.enviar("POST", rutaSub, Map.of("revision", revResp + 1), true, Recorrido.con(Recorrido.clave()))
                .codigo()).isEqualTo("SUBSANACION_NO_APLICA");
        // El borrador nuevo se completa y se vuelve a remitir: aparece como subsanacion en la bandeja.
        r.subir("DOC_ANTECEDENTES", Map.of());
        Resp otraVez = r.remitir();
        assertThat(otraVez.status()).as(otraVez.body()).isEqualTo(200);
        assertThat(r.b.apiRevisor.get("/api/v1/revision/bandeja").json().at("/items/0/esSubsanacion").asBoolean()).isTrue();
        // El historial de versiones conserva el enlace al origen.
        JsonNode versiones = r.b.api1.get("/api/v1/expedientes/" + r.expediente + "/versiones").json();
        assertThat(versiones.get(0).path("origenNumero").asInt()).isEqualTo(1);
        assertThat(versiones.get(1).path("estado").asText()).isEqualTo("SUPERADA");
    }

    @Test
    void historialDeRemitidosYAgendaVaciaSinCitas() {
        Recorrido r = listo(bufete());
        assertThat(r.b.api1.get("/api/v1/expedientes?remitidos=true").json().path("total").asInt()).isZero();
        Recorrido.exigir(r.remitir(), 200);
        JsonNode lista = r.b.api1.get("/api/v1/expedientes?remitidos=true&sort=REMISION").json();
        assertThat(lista.path("total").asInt()).isEqualTo(1);
        assertThat(lista.at("/items/0/remitidaEn").asText()).isNotBlank();
        assertThat(r.b.api1.get("/api/v1/agenda/citas").json().path("total").asInt()).isZero();
    }
}
