package pa.tramites.portal.seguridad;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/**
 * HU-112 / HU-116 / HU-117 con datos reales (F3/F4): acceso cruzado entre abogados del MISMO bufete y entre bufetes
 * (UUID cambiado), por la API cruda y por SQL como tm_app. Cada intento queda en target/seguridad/.
 */
@Tag("HU-112")
@Tag("HU-116")
@Tag("HU-117")
class AccesoCruzadoRelacionTest extends ApiTestBase {

    private final List<String> intentos = new ArrayList<>();

    private void registrar(String descripcion, String esperado, boolean cumple) {
        intentos.add(String.format("%02d. %s -> esperado: %s -> %s", intentos.size() + 1, descripcion, esperado,
                cumple ? "OK" : "FALLO"));
        assertThat(cumple).as(descripcion).isTrue();
    }

    private void api404(String descripcion, Resp r) {
        registrar(descripcion, "404 uniforme", r.status() == 404 && "NO_ENCONTRADO".equals(r.codigo()));
    }

    private void documentar(String nombre) throws IOException {
        Path informe = Path.of("target", "seguridad", nombre + ".txt");
        Files.createDirectories(informe.getParent());
        Files.write(informe, intentos, StandardCharsets.UTF_8);
    }

    @Test
    void abogadoDeOtraCarteraDelMismoBufeteYAbogadoDeOtroBufeteNoTocanClientesNiExpedientes() throws IOException {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Cruce A");
        BufetePrueba otro = new BufetePrueba(this, escenario(), "Bufete Cruce B");
        UUID cliente = BufetePrueba.cliente(b.api1, "Victima", "Cartera");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        String pasaporte = (String) Escenario.escalar("select pasaporte from portal.cliente where cliente_id = ?", cliente);

        Map<String, ApiClient> atacantes = Map.of("abogado2 (mismo bufete)", b.api2, "abogado de OTRO bufete", otro.api1);
        for (Map.Entry<String, ApiClient> a : atacantes.entrySet()) {
            ApiClient api = a.getValue();
            String quien = a.getKey();
            String c = "/api/v1/clientes/" + cliente;
            String e = "/api/v1/expedientes/" + exp;
            Map<String, Object> edicion = BufetePrueba.clienteJson("Hack", "Hack", 2);
            edicion.put("revision", 1);
            api404(quien + " GET cliente ajeno por UUID", api.get(c));
            api404(quien + " PUT cliente ajeno", api.put(c, edicion));
            api404(quien + " PUT ruex ajeno", api.put(c + "/ruex", Map.of("ruex", "HACK-1", "revision", 1)));
            api404(quien + " GET titularidad ajena", api.get(c + "/titularidad"));
            api404(quien + " POST archivar ajeno", api.post(c + "/archivar", null));
            api404(quien + " POST reactivar ajeno", api.post(c + "/reactivar", null));
            api404(quien + " GET delegaciones ajenas", api.get(c + "/delegaciones"));
            api404(quien + " POST delegar cliente ajeno", api.post(c + "/delegaciones", Map.of("asistenteId", b.asistente.id().toString())));
            api404(quien + " GET expedientes del cliente ajeno", api.get(c + "/expedientes"));
            api404(quien + " GET expediente ajeno por UUID", api.get(e));
            api404(quien + " GET asignaciones de expediente ajeno", api.get(e + "/asignaciones"));
            api404(quien + " POST vencimiento en expediente ajeno",
                    api.post(e + "/vencimiento", Map.of("venceEn", BufetePrueba.hoy().plusDays(3).toString(), "motivo", "x", "revision", 1)));
            api404(quien + " POST revisor en expediente ajeno", api.post(e + "/revisor", Map.of("revisorId", b.revisor.id().toString(), "revision", 1)));
            api404(quien + " POST abrir expediente en cliente ajeno",
                    api.post("/api/v1/expedientes", Map.of("clienteId", cliente.toString(), "modalidadId", 1)));
            registrar(quien + " lista de clientes sin el cliente ajeno", "vacio",
                    !api.get("/api/v1/clientes?estado=TODOS").body().contains(cliente.toString()));
            registrar(quien + " lista de expedientes sin el expediente ajeno", "vacio",
                    !api.get("/api/v1/expedientes").body().contains(exp.toString()));
            registrar(quien + " busqueda por nombre del cliente ajeno", "0 resultados",
                    api.get("/api/v1/clientes?q=Victima&estado=TODOS").json().path("total").asInt() == 0);
            registrar(quien + " busqueda por pasaporte como nombre", "0 resultados",
                    api.get("/api/v1/clientes?q=" + pasaporte).json().path("total").asInt() == 0);
            registrar(quien + " agenda y vencidos sin el caso ajeno", "vacio",
                    api.get("/api/v1/agenda").json().path("total").asInt() == 0
                            && api.get("/api/v1/expedientes/vencidos").json().path("total").asInt() == 0);
            registrar(quien + " pre-chequeo de duplicado no revela al cliente ajeno", "sin id ni nombre",
                    !api.get("/api/v1/clientes/duplicado?nacionalidad=2&pasaporte=" + pasaporte).body().contains(cliente.toString()));
        }
        // Un UUID del cliente puesto como bufeteId / cabecera no cambia nada.
        registrar("cabecera X-Bufete-Id del bufete B no da acceso al cliente de A", "404",
                otro.api1.enviar("GET", "/api/v1/clientes/" + cliente, null, true, Map.of("X-Bufete-Id", b.id.toString())).status() == 404);
        // Nada cambio en el cliente.
        registrar("el cliente sigue intacto tras los intentos", "intacto",
                b.api1.get("/api/v1/clientes/" + cliente).json().path("nombres").asText().equals("Victima")
                        && b.api1.get("/api/v1/clientes/" + cliente).json().path("revision").asInt() == 1);
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where objeto_id = ? and accion <> 'CLIENTE_CREADO' "
                + "and accion <> 'EXPEDIENTE_CREADO'", cliente)).isZero();
        assertThat(intentos.size()).isGreaterThanOrEqualTo(40);
        documentar("AccesoCruzadoRelacion");
    }

    @Test
    void sqlComoTmAppConOtroBufeteNoVeNiEscribeCartera() throws IOException {
        BufetePrueba a = new BufetePrueba(this, escenario(), "Bufete SQL A");
        BufetePrueba bb = new BufetePrueba(this, escenario(), "Bufete SQL B");
        UUID cliente = BufetePrueba.cliente(a.api1, "Sql", "Cliente");
        UUID exp = BufetePrueba.expedienteId(a.api1, cliente, BufetePrueba.MATRIMONIO);
        a.api1.post("/api/v1/clientes/" + cliente + "/delegaciones", Map.of("asistenteId", a.asistente.id().toString()));
        a.api1.put("/api/v1/clientes/" + cliente, withRevision(BufetePrueba.clienteJson("Sql2", "Cliente", 2), 1));

        // Contexto del bufete B leyendo filas de A: 0 en TODAS las tablas nuevas con bufete_id.
        for (String tabla : new String[] {"cliente", "cliente_cambio", "asignacion_historial", "delegacion", "expediente",
            "expediente_version", "expediente_hito", "requisito_expediente", "expediente_version_preparador",
            "expediente_secuencia", "notificacion"}) {
            long visibles = AccesoSql.contar(bb.id, "select count(*) from portal." + tabla + " where bufete_id = ?", a.id);
            registrar("SQL select " + tabla + " de A con contexto B", "0 filas", visibles == 0);
        }
        registrar("SQL select cliente por UUID de A con contexto B", "0 filas",
                AccesoSql.contar(bb.id, "select count(*) from portal.cliente where cliente_id = ?", cliente) == 0);
        registrar("SQL select cliente por pasaporte con contexto B", "0 filas",
                AccesoSql.contar(bb.id, "select count(*) from portal.cliente where pasaporte like 'PRB-%'") == 0);
        registrar("SQL sin contexto: cliente", "0 filas", AccesoSql.contar(null, "select count(*) from portal.cliente") == 0);
        registrar("SQL sin contexto: expediente", "0 filas", AccesoSql.contar(null, "select count(*) from portal.expediente") == 0);
        registrar("SQL contexto de proveedor no ve clientes", "0 filas",
                countAs("select count(*) from portal.cliente") == 0);
        registrar("SQL relacion de acceso: fn_nivel_cliente de A con contexto B", "NULL",
                AccesoSql.contar(bb.id, "select count(*) from (select portal.fn_nivel_cliente(?::uuid) as n) t where n is not null", cliente) == 0);

        // Escrituras cruzadas.
        registrar("SQL update cliente de A con contexto B", "0 filas afectadas",
                AccesoSql.ejecutar(bb.id, "update portal.cliente set nombres = 'x' where cliente_id = ?", cliente).filas() == 0);
        registrar("SQL delete cliente (sin privilegio DELETE)", "42501",
                "42501".equals(AccesoSql.ejecutar(a.id, "delete from portal.cliente where cliente_id = ?", cliente).sqlState()));
        registrar("SQL insert de cliente en A con contexto B", "42501 (RLS)",
                "42501".equals(AccesoSql.ejecutar(bb.id, "insert into portal.cliente (bufete_id, nombres, apellidos, nacionalidad_id, "
                        + "pasaporte, abogado_titular_id) values (?, 'h', 'h', 2, 'HACK-0001', ?)", a.id, a.abg1.id()).sqlState()));
        registrar("SQL cliente de A con titular de B (FK compuesta)", "23503",
                "23503".equals(AccesoSql.ejecutar(a.id, "insert into portal.cliente (bufete_id, nombres, apellidos, nacionalidad_id, "
                        + "pasaporte, abogado_titular_id) values (?, 'h', 'h', 2, 'HACK-0002', ?)", a.id, bb.abg1.id()).sqlState()));
        registrar("SQL cambiar el titular de A a un miembro de B (FK compuesta)", "error",
                AccesoSql.ejecutar(a.id, "update portal.cliente set abogado_titular_id = ? where cliente_id = ?",
                        bb.abg1.id(), cliente).fallo());
        registrar("SQL delegacion hacia un asistente de B (FK compuesta)", "23503",
                "23503".equals(AccesoSql.ejecutar(a.id, "insert into portal.delegacion (bufete_id, asistente_id, cliente_id, otorgada_por) "
                        + "values (?, ?, ?, ?)", a.id, bb.asistente.id(), cliente, a.abg1.id()).sqlState()));
        registrar("SQL expediente de A con responsable de B (FK compuesta)", "23503",
                "23503".equals(AccesoSql.ejecutar(a.id, "update portal.expediente set responsable_id = ? where expediente_id = ?",
                        bb.abg1.id(), exp).sqlState()) || AccesoSql.ejecutar(a.id,
                        "update portal.expediente set responsable_id = ? where expediente_id = ?", bb.abg1.id(), exp).fallo());
        registrar("SQL notificacion de A para un usuario de B (FK compuesta)", "23503",
                "23503".equals(AccesoSql.ejecutar(a.id, "insert into portal.notificacion (bufete_id, usuario_id, tipo, titulo, clave_dedup) "
                        + "values (?, ?, 'SISTEMA', 't', 'k')", a.id, bb.abg1.id()).sqlState()));
        registrar("SQL historial de titularidad es append-only", "error",
                AccesoSql.ejecutar(a.id, "update portal.asignacion_historial set motivo = 'x' where cliente_id = ?", cliente).fallo()
                        && AccesoSql.ejecutar(a.id, "delete from portal.asignacion_historial where cliente_id = ?", cliente).fallo());
        registrar("SQL cliente_cambio es append-only", "error",
                AccesoSql.ejecutar(a.id, "delete from portal.cliente_cambio where cliente_id = ?", cliente).fallo());
        registrar("SQL delegacion: no se reabre una revocada ni se cambia al asistente", "error",
                AccesoSql.ejecutar(a.id, "update portal.delegacion set asistente_id = ? where cliente_id = ?", a.abg2.id(), cliente).fallo());
        registrar("SQL tm_app no puede truncar ni borrar expedientes", "42501",
                "42501".equals(AccesoSql.ejecutar(a.id, "delete from portal.expediente where expediente_id = ?", exp).sqlState()));
        assertThat(Escenario.contar("select count(*) from portal.cliente where cliente_id = ? and nombres = 'Sql2'", cliente)).isEqualTo(1);
        assertThat(intentos.size()).isGreaterThanOrEqualTo(25);
        documentar("AccesoCruzadoRelacionSql");
    }

    /** Cuenta filas con contexto de proveedor (sin bufete). */
    private long countAs(String sql) {
        try (var c = pa.tramites.portal.testsupport.PostgresTestSupport.dataSourceApp().getConnection()) {
            c.setAutoCommit(false);
            try (var st = c.createStatement()) {
                st.execute("select set_config('app.bufete_id', '', true), set_config('app.usuario_id', '', true), "
                        + "set_config('app.rol', 'PROVEEDOR', true)");
                try (var rs = st.executeQuery(sql)) {
                    rs.next();
                    return rs.getLong(1);
                }
            } finally {
                c.rollback();
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, Object> withRevision(Map<String, Object> cuerpo, int revision) {
        cuerpo.put("revision", revision);
        return cuerpo;
    }
}
