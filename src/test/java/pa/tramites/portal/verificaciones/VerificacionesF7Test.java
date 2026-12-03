package pa.tramites.portal.verificaciones;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.FormularioPrueba;
import pa.tramites.portal.testsupport.Recorrido;

/**
 * Reglas criticas de la F7 (caso 7 y 8): null no es "No coincide", fallos tecnicos registrados, reintentos acotados,
 * sin autorizacion no se consulta, editar invalida (historial intacto), manual exige fuente, simulado rotulado.
 */
@Tag("HU-079")
@Tag("HU-085")
class VerificacionesF7Test extends ApiTestBase {

    private static final String IDENTIDAD = "VER_TE_IDENTIDAD";
    private static final String VINCULO = "VER_TE_VINCULO";
    private static final String FECHA_PAR = "2025-03-12";

    @org.junit.jupiter.api.AfterAll
    static void restaurarConectores() {
        Recorrido.restaurarConectores();
    }

    private BufetePrueba bufete() {
        return new BufetePrueba(this, escenario(), "Bufete F7");
    }

    @Test
    void coincideNoCoincideYDesconocidoSeMapeanSinConfundirNulos() {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        Recorrido r = Recorrido.matrimonio(this, bufete(), "DEMO-C-1-1", "2025-02-10");
        // Identidad: ultimo digito del documento 1 (impar) -> No coincide; vinculo: dia 10 -> respuesta nula (Desconocido).
        JsonNode id = r.comprobarOk(IDENTIDAD);
        assertThat(id.path("estado").asText()).isEqualTo("NO_COINCIDE");
        assertThat(id.path("coincide").asBoolean(true)).isFalse();
        assertThat(id.path("sello").asText()).isEqualTo("SIMULADO");
        JsonNode vin = r.comprobarOk(VINCULO);
        assertThat(vin.path("estado").asText()).isEqualTo("DESCONOCIDO");
        assertThat(vin.has("coincide")).isTrue();
        assertThat(vin.path("coincide").isNull()).as("null no es No coincide").isTrue();
        assertThat(vin.path("puedeReintentar").asBoolean()).isTrue();
        // Coincide: documento par.
        Recorrido ok = Recorrido.matrimonio(this, bufete(), "DEMO-C-2-2", FECHA_PAR);
        assertThat(ok.comprobarOk(IDENTIDAD).path("coincide").asBoolean()).isTrue();
        assertThat(ok.comprobarOk(VINCULO).path("estado").asText()).isEqualTo("COINCIDE");
    }

    @Test
    void sinConexionYTimeoutNuncaSePersistenComoNoCoincideNiGuardanDatosPersonales() {
        Recorrido.conectores(this, "SIMULADO", 300, 3, 1000);
        Recorrido r = Recorrido.matrimonio(this, bufete(), "DEMO-C-LENTO-2", FECHA_PAR);
        JsonNode lento = r.comprobarOk(IDENTIDAD);
        assertThat(lento.path("estado").asText()).isEqualTo("SIN_CONEXION");
        assertThat(lento.path("coincide").isNull()).isTrue();
        JsonNode historial = r.b.api1.get("/api/v1/verificaciones/" + lento.path("id").asText() + "/intentos").json();
        assertThat(historial.at("/intentos/0/resultadoTecnico").asText()).isEqualTo("TIMEOUT");
        assertThat(historial.at("/intentos/0/correlacion").asText()).isNotBlank();
        // La BD lo impide tambien por SQL directo (D06): false + SIN_CONEXION viola el CHECK de coherencia.
        AccesoSql.Resultado malo = AccesoSql.ejecutar(r.b.id, "update portal.consulta_externa set coincide = false "
                + "where consulta_id = ?::uuid", lento.path("id").asText());
        assertThat(malo.fallo()).isTrue();
        assertThat(malo.sqlState()).isEqualTo("23514");
        // Los intentos no guardan el documento del conyuge ni ningun valor transmitido.
        assertThat(Escenario.contar("select count(*) from portal.consulta_intento i join portal.consulta_externa c using (consulta_id) "
                + "where c.consulta_id = ?::uuid and (coalesce(i.codigo_error, '') ilike '%DEMO-C%')", lento.path("id").asText()))
                .isZero();
        // Error de red simulado.
        Recorrido red = Recorrido.matrimonio(this, bufete(), "DEMO-C-ERROR-2", FECHA_PAR);
        assertThat(red.comprobarOk(IDENTIDAD).path("estado").asText()).isEqualTo("SIN_CONEXION");
    }

    @Test
    void modoSinConexionRegistraIndisponibilidadYReintentosEstanAcotados() {
        Recorrido.conectores(this, "SIN_CONEXION", 8000, 2, 1000);
        Recorrido r = Recorrido.matrimonio(this, bufete(), "DEMO-C-3-2", FECHA_PAR);
        JsonNode c = r.comprobarOk(IDENTIDAD);
        assertThat(c.path("estado").asText()).isEqualTo("SIN_CONEXION");
        assertThat(c.path("sello").isMissingNode() || c.path("sello").isNull()).as("no hay sello: no fue simulado").isTrue();
        String id = c.path("id").asText();
        // max_intentos = 2: el primer intento ya cuenta; el reintento 2 se permite y el 3 se rechaza.
        Resp reintento = r.b.api1.enviar("POST", "/api/v1/verificaciones/" + id + "/reintentar", null, true, Recorrido.con(Recorrido.clave()));
        assertThat(reintento.status()).as(reintento.body()).isEqualTo(201);
        Resp tercero = r.b.api1.enviar("POST", "/api/v1/verificaciones/" + id + "/reintentar", null, true, Recorrido.con(Recorrido.clave()));
        assertThat(tercero.status()).isEqualTo(409);
        assertThat(tercero.codigo()).isEqualTo("REINTENTOS_AGOTADOS");
        assertThat(Escenario.contar("select count(*) from portal.consulta_intento where consulta_id = ?::uuid", id)).isEqualTo(2);
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
    }

    @Test
    void sinAutorizacionVigenteNoSeConsultaYSeIdentificaAlCliente() {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        BufetePrueba b = bufete();
        UUID cliente = BufetePrueba.cliente(b.api1, "Sin", "Autorizacion");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        Map<String, Object> datos = FormularioPrueba.matrimonio();
        FormularioPrueba.guardarOk(b.api1, exp, datos);
        JsonNode ver = b.api1.get("/api/v1/expedientes/" + exp + "/verificaciones").json();
        String requisito = ver.at("/requisitos/0/requisitoId").asText();
        Resp r = b.api1.enviar("POST", "/api/v1/expedientes/" + exp + "/verificaciones", Map.of("requisitoId", requisito), true,
                Recorrido.con(Recorrido.clave()));
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.codigo()).isEqualTo("SIN_AUTORIZACION_CONSULTA");
        assertThat(ver.at("/requisitos/0/autorizacionVigente").asBoolean(true)).isFalse();
        assertThat(Escenario.contar("select count(*) from portal.consulta_externa where expediente_id = ?", exp)).isZero();
        // Sin la cabecera Idempotency-Key tampoco se acepta.
        Resp sinClave = b.api1.post("/api/v1/expedientes/" + exp + "/verificaciones", Map.of("requisitoId", requisito));
        assertThat(sinClave.status()).isEqualTo(400);
        assertThat(sinClave.codigo()).isEqualTo("IDEMPOTENCIA_REQUERIDA");
    }

    @Test
    void editarUnDatoTransmitidoInvalidaLaComprobacionYConservaElHistorial() {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        Recorrido r = Recorrido.matrimonio(this, bufete(), "DEMO-C-4-2", FECHA_PAR);
        JsonNode identidad = r.comprobarOk(IDENTIDAD);
        JsonNode vinculo = r.comprobarOk(VINCULO);
        assertThat(identidad.path("estado").asText()).isEqualTo("COINCIDE");
        // Cambia la fecha del matrimonio: solo el vinculo (que la transmite) se invalida; la identidad sigue valida.
        Map<String, Object> datos = FormularioPrueba.matrimonio();
        datos.put("conyuge_documento_id", "DEMO-C-4-2");
        datos.put("fecha_matrimonio", "2025-03-14");
        FormularioPrueba.guardarOk(r.b.api1, r.expediente, datos);
        JsonNode ver = r.b.api1.get("/api/v1/expedientes/" + r.expediente + "/verificaciones").json();
        assertThat(estado(ver, VINCULO)).isEqualTo("INVALIDADA");
        assertThat(estado(ver, IDENTIDAD)).isEqualTo("COINCIDE");
        JsonNode inv = consulta(ver, VINCULO);
        assertThat(inv.path("estadoPrevio").asText()).as("el historial conserva lo que fue").isEqualTo("COINCIDE");
        assertThat(inv.path("coincide").isNull()).isTrue();
        assertThat(Escenario.contar("select count(*) from portal.consulta_intento where consulta_id = ?::uuid",
                vinculo.path("id").asText())).as("los intentos no se borran").isEqualTo(1);
        // Cambiar el documento del conyuge invalida tambien la identidad; volver a comprobar crea una consulta nueva.
        datos.put("conyuge_documento_id", "DEMO-C-4-4");
        FormularioPrueba.guardarOk(r.b.api1, r.expediente, datos);
        assertThat(estado(r.b.api1.get("/api/v1/expedientes/" + r.expediente + "/verificaciones").json(), IDENTIDAD))
                .isEqualTo("INVALIDADA");
        assertThat(r.comprobarOk(IDENTIDAD).path("estado").asText()).isEqualTo("COINCIDE");
        assertThat(Escenario.contar("select count(*) from portal.consulta_externa where expediente_id = ? and requisito_id = ?::uuid",
                r.expediente, r.requisito(IDENTIDAD).toString())).as("la anterior queda como historial").isEqualTo(2);
        assertThat(Escenario.contar("select count(*) from portal.consulta_externa where requisito_id = ?::uuid and vigente",
                r.requisito(IDENTIDAD).toString())).isEqualTo(1);
    }

    @Test
    void manualExigeFuenteYReferenciaYQuedaRotulado() {
        Recorrido.conectores(this, "SIN_CONEXION", 8000, 3, 1000);
        Recorrido r = Recorrido.matrimonio(this, bufete(), "DEMO-C-5-2", FECHA_PAR);
        String req = r.requisito(IDENTIDAD).toString();
        Resp sinFuente = r.b.api1.enviar("POST", "/api/v1/expedientes/" + r.expediente + "/verificaciones/manual",
                Map.of("requisitoId", req, "resultado", "COINCIDE", "fuente", " ", "referencia", ""), true, Recorrido.con(Recorrido.clave()));
        assertThat(sinFuente.status()).isEqualTo(422);
        assertThat(sinFuente.json().path("campos").size()).isEqualTo(2);
        Resp ok = r.b.api1.enviar("POST", "/api/v1/expedientes/" + r.expediente + "/verificaciones/manual",
                Map.of("requisitoId", req, "resultado", "COINCIDE", "fuente", "Certificación presencial", "referencia", "TE-123"),
                true, Recorrido.con(Recorrido.clave()));
        assertThat(ok.status()).as(ok.body()).isEqualTo(201);
        assertThat(ok.json().path("sello").asText()).isEqualTo("MANUAL");
        assertThat(ok.json().path("origen").asText()).isEqualTo("MANUAL");
        assertThat(ok.json().path("coincide").asBoolean()).isTrue();
        assertThat(ok.json().at("/registradaPor/id").asText()).isEqualTo(r.b.abg1.id().toString());
        // Por SQL directo tampoco: el CHECK exige fuente y referencia en una comprobacion manual.
        AccesoSql.Resultado malo = AccesoSql.ejecutar(r.b.id, "update portal.consulta_externa set fuente_manual = '' "
                + "where consulta_id = ?::uuid", ok.json().path("id").asText());
        assertThat(malo.fallo()).isTrue();
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
    }

    @Test
    void limiteDelProveedorYContratoMinimoVisible() {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1);
        Recorrido r = Recorrido.matrimonio(this, bufete(), "DEMO-C-6-2", FECHA_PAR);
        JsonNode contrato = r.b.api1.get("/api/v1/expedientes/" + r.expediente + "/verificaciones/" + r.requisito(IDENTIDAD) + "/contrato").json();
        List<String> claves = contrato.path("campos").findValuesAsText("clave");
        assertThat(claves).containsExactly("conyuge_documento_id", "conyuge_nombre");
        assertThat(contrato.path("listo").asBoolean()).isTrue();
        assertThat(contrato.path("leyenda").asText()).contains("no se transmite ningún otro dato");
        assertThat(r.comprobar(IDENTIDAD).status()).isEqualTo(201);
        Resp segunda = r.comprobar(VINCULO);
        assertThat(segunda.status()).isEqualTo(429);
        assertThat(segunda.codigo()).isEqualTo("LIMITE_PROVEEDOR");
        assertThat(segunda.cabecera("Retry-After")).isNotBlank();
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
    }

    @Test
    void laMismaClaveDevuelveLaMismaRespuestaSinConsultarOtraVez() {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        Recorrido r = Recorrido.matrimonio(this, bufete(), "DEMO-C-7-2", FECHA_PAR);
        String clave = Recorrido.clave();
        Resp primera = r.comprobar(r.b.api1, IDENTIDAD, clave);
        Resp repetida = r.comprobar(r.b.api1, IDENTIDAD, clave);
        assertThat(primera.status()).isEqualTo(201);
        assertThat(repetida.status()).isEqualTo(201);
        assertThat(repetida.cabecera("Idempotent-Replay")).isEqualTo("true");
        assertThat(repetida.json().path("id").asText()).isEqualTo(primera.json().path("id").asText());
        assertThat(Escenario.contar("select count(*) from portal.consulta_externa where requisito_id = ?::uuid",
                r.requisito(IDENTIDAD).toString())).isEqualTo(1);
        // La misma clave con OTRA peticion es un error.
        Resp otra = r.comprobar(r.b.api1, VINCULO, clave);
        assertThat(otra.status()).isEqualTo(422);
        assertThat(otra.codigo()).isEqualTo("IDEMPOTENCIA_CONFLICTO");
    }

    @Test
    void unaRespuestaTardiaDeUnDatoQueYaCambioSeDescarta() throws Exception {
        Recorrido.conectores(this, "SIMULADO", 4000, 3, 1000);
        Recorrido r = Recorrido.matrimonio(this, bufete(), "DEMO-C-DEMORA-2", FECHA_PAR);
        java.util.concurrent.CompletableFuture<Resp> llamada = java.util.concurrent.CompletableFuture.supplyAsync(
                () -> r.comprobar(IDENTIDAD));
        Thread.sleep(700);
        // Mientras la entidad "piensa", el abogado corrige el nombre del conyuge (un dato transmitido).
        Map<String, Object> datos = FormularioPrueba.matrimonio();
        datos.put("conyuge_documento_id", "DEMO-C-DEMORA-2");
        datos.put("fecha_matrimonio", FECHA_PAR);
        datos.put("conyuge_nombre", "Nombre Corregido");
        FormularioPrueba.guardarOk(r.b.api1, r.expediente, datos);
        Resp resp = llamada.get();
        assertThat(resp.status()).as(resp.body()).isEqualTo(201);
        assertThat(resp.json().path("estado").asText()).as("la respuesta tardia no valida datos modificados").isEqualTo("INVALIDADA");
        assertThat(resp.json().path("coincide").isNull()).isTrue();
    }

    private static String estado(JsonNode ver, String codigo) {
        return consulta(ver, codigo).path("estado").asText();
    }

    private static JsonNode consulta(JsonNode ver, String codigo) {
        for (JsonNode req : ver.path("requisitos")) {
            if (codigo.equals(req.path("codigo").asText())) {
                return req.path("consulta");
            }
        }
        throw new IllegalStateException("Sin " + codigo);
    }

    @Test
    void duranteLaLlamadaExternaNoHayTransaccionNiBloqueoAbiertoEnLaBd() throws Exception {
        Recorrido.conectores(this, "SIMULADO", 3000, 3, 1000);
        Recorrido r = Recorrido.matrimonio(this, bufete(), "DEMO-C-DEMORA-2", FECHA_PAR);
        java.util.concurrent.CompletableFuture<Resp> llamada = java.util.concurrent.CompletableFuture.supplyAsync(
                () -> r.comprobar(IDENTIDAD));
        Thread.sleep(900);   // la entidad simulada esta "pensando" (DEMORA = la mitad del plazo)
        assertThat(llamada.isDone()).as("la llamada sigue en curso").isFalse();
        assertThat(Escenario.contar("select count(*) from pg_stat_activity where datname = current_database() "
                + "and usename = 'tm_app' and state like 'idle in transaction%'")).as("ninguna transaccion retenida").isZero();
        assertThat(Escenario.contar("select count(*) from pg_locks l join pg_stat_activity a using (pid) "
                + "where a.usename = 'tm_app' and l.granted and l.locktype in ('transactionid', 'advisory')")).isZero();
        assertThat(llamada.get().status()).isEqualTo(201);
    }

    @Test
    void laConfiguracionDeConectoresNuncaTocaSecretosYSoloLaEditaElProveedor() {
        BufetePrueba b = bufete();
        Map<String, Object> cfg = Map.of("modo", "SIMULADO", "vigenciaDias", 30, "timeoutMs", 8000, "maxIntentos", 3,
                "limitePorMinuto", 30, "secretoRef", "TE_API_KEY");
        assertThat(b.api1.put("/api/v1/proveedor/integraciones/TE", cfg).status()).as("un abogado no configura conectores").isEqualTo(403);
        assertThat(b.apiAdmin.put("/api/v1/proveedor/integraciones/TE", cfg).status()).isEqualTo(403);
        var proveedor = sesion(escenario().crearProveedor("prov"));
        Map<String, Object> conSecreto = new java.util.LinkedHashMap<>(cfg);
        conSecreto.put("secretoRef", "sk-live-abc123");   // un valor, no el nombre de una variable
        Resp rechazo = proveedor.put("/api/v1/proveedor/integraciones/TE", conSecreto);
        assertThat(rechazo.status()).isEqualTo(422);
        assertThat(rechazo.body()).doesNotContain("sk-live-abc123");
        assertThat(proveedor.put("/api/v1/proveedor/integraciones/TE", Map.of("modo", "SIMULADO")).status()).as("faltan rangos").isEqualTo(422);
        assertThat(proveedor.put("/api/v1/proveedor/integraciones/XX", cfg).status()).isEqualTo(404);
        Resp ok = proveedor.put("/api/v1/proveedor/integraciones/TE", cfg);
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(ok.json().path("secretoRef").asText()).isEqualTo("TE_API_KEY");
        assertThat(ok.json().path("secretoConfigurado").asBoolean()).as("la variable no existe en el entorno de pruebas").isFalse();
        // El estado publico no lleva secretos ni nombres de variable.
        Resp estado = b.api1.get("/api/v1/integraciones/estado");
        assertThat(estado.status()).isEqualTo(200);
        assertThat(estado.body()).doesNotContain("API_KEY").doesNotContain("secreto");
        // Prueba de contrato del adaptador simulado: afirmativa, negativa, nula e indisponibilidad.
        Resp prueba = proveedor.post("/api/v1/proveedor/integraciones/TE/probar", Map.of());
        assertThat(prueba.status()).isEqualTo(200);
        assertThat(prueba.json().path("aprobada").asBoolean()).isTrue();
        assertThat(prueba.json().path("casos").size()).isEqualTo(4);
        Recorrido.restaurarConectores();
    }
}
