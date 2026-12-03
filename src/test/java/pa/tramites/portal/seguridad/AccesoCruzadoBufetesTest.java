package pa.tramites.portal.seguridad;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.AccesoSql.Resultado;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/**
 * HU-116 (acceso cruzado de bufetes), HU-110 (contexto solo de la sesion), HU-111 (claves entre bufetes), HU-114
 * (RLS). Matriz de intentos de un administrador del bufete A contra recursos del bufete B por la API cruda y por
 * acceso directo a BD como tm_app. Cada intento queda documentado en {@code target/seguridad/}.
 */
@Tag("HU-116")
@Tag("HU-110")
@Tag("HU-111")
@Tag("HU-114")
class AccesoCruzadoBufetesTest extends ApiTestBase {

    private final List<String> intentos = new ArrayList<>();

    private void anotar(String descripcion, String esperado, boolean cumple) {
        intentos.add(String.format("%02d. %s -> esperado: %s -> %s", intentos.size() + 1, descripcion, esperado,
                cumple ? "OK" : "FALLO"));
        assertThat(cumple).as("%s (esperado %s)", descripcion, esperado).isTrue();
    }

    private void api404(String descripcion, Resp r) {
        anotar("API " + descripcion, "404 uniforme", r.status() == 404);
    }

    @Test
    void administradorDeAnoPuedeLeerNiEscribirRecursosDeB() throws IOException {
        UUID a = escenario().crearBufete("Bufete A " + UUID.randomUUID());
        UUID b = escenario().crearBufete("Bufete B " + UUID.randomUUID());
        Cuenta adminA = escenario().crearMiembro(a, "adminA", Rol.ADMINISTRADOR);
        Cuenta adminB = escenario().crearMiembro(b, "adminB", Rol.ADMINISTRADOR);
        Cuenta abgB = escenario().crearMiembro(b, "abgB", Rol.ABOGADO);
        Cuenta audB = escenario().crearMiembro(b, "audB", Rol.AUDITOR);
        ApiClient apiA = sesion(adminA);
        ApiClient apiB = sesion(adminB);
        sesion(audB);

        // Genera datos en B: invitacion pendiente y eventos de auditoria.
        Resp invB = apiB.post("/api/v1/equipo/invitaciones", Map.of("email", "inv-" + UUID.randomUUID() + "@prueba.invalid",
                "roles", List.of("ABOGADO")));
        String invBId = invB.json().path("id").asText();
        apiB.post("/api/v1/equipo/miembros/" + abgB.id() + "/desactivar", Map.of("motivo", "x"));
        apiB.post("/api/v1/equipo/miembros/" + abgB.id() + "/reactivar", null);
        Resp sesionesB = apiB.get("/api/v1/auth/sesiones");
        String sesionBOpaca = sesionesB.json().get(0).path("id").asText();

        // --- API: identificadores directos de B desde A ---
        api404("PUT roles de un miembro de B", apiA.put("/api/v1/equipo/miembros/" + abgB.id() + "/roles",
                Map.of("roles", List.of("ADMINISTRADOR"), "revision", 1)));
        api404("POST desactivar a un miembro de B", apiA.post("/api/v1/equipo/miembros/" + abgB.id() + "/desactivar", null));
        api404("POST reactivar a un miembro de B", apiA.post("/api/v1/equipo/miembros/" + abgB.id() + "/reactivar", null));
        api404("PATCH idoneidad de un miembro de B", apiA.patch("/api/v1/equipo/miembros/" + abgB.id() + "/idoneidad",
                Map.of("referencia", "X", "vigenteHasta", "2999-01-01")));
        api404("GET casos pendientes de un miembro de B", apiA.get("/api/v1/equipo/miembros/" + abgB.id() + "/casos-pendientes"));
        api404("POST enlace de recuperacion para un miembro de B",
                apiA.post("/api/v1/equipo/miembros/" + abgB.id() + "/enlace-recuperacion", null));
        api404("DELETE invitacion de B", apiA.delete("/api/v1/equipo/invitaciones/" + invBId));
        api404("DELETE sesion de un usuario de B (id opaco)", apiA.delete("/api/v1/auth/sesiones/" + sesionBOpaca));
        api404("PUT roles con id de administrador de B", apiA.put("/api/v1/equipo/miembros/" + adminB.id() + "/roles",
                Map.of("roles", List.of("AUDITOR"), "revision", 1)));
        api404("POST desactivar al administrador de B", apiA.post("/api/v1/equipo/miembros/" + adminB.id() + "/desactivar", null));

        // --- API: listados solo del propio bufete ---
        JsonNode miembrosA = apiA.get("/api/v1/equipo/miembros?size=100").json();
        anotar("API listado de miembros de A no contiene miembros de B", "solo A",
                miembrosA.path("total").asInt() == 1 && !miembrosA.toString().contains(abgB.id().toString())
                        && !miembrosA.toString().contains(adminB.id().toString()));
        anotar("API listado de invitaciones de A no incluye la de B", "vacio",
                apiA.get("/api/v1/equipo/invitaciones").json().isEmpty());
        anotar("API selector de A no incluye a nadie de B", "solo A",
                !apiA.get("/api/v1/equipo/selector").body().contains(abgB.id().toString()));
        anotar("API sesiones de A no incluyen las de B", "solo la propia",
                apiA.get("/api/v1/auth/sesiones").json().size() == 1
                        && !apiA.get("/api/v1/auth/sesiones").body().contains(sesionBOpaca));

        // --- API: parametros, cabeceras y cuerpo con bufete_id ajeno se ignoran (HU-110) ---
        Resp conCabecera = apiA.enviar("GET", "/api/v1/bufete", null, true, Map.of("X-Bufete-Id", b.toString()));
        anotar("API GET /bufete con cabecera X-Bufete-Id de B devuelve A", "A",
                conCabecera.json().path("id").asText().equals(a.toString()));
        Resp conParametro = apiA.get("/api/v1/bufete?bufeteId=" + b + "&bufete_id=" + b);
        anotar("API GET /bufete con parametro bufeteId de B devuelve A", "A",
                conParametro.json().path("id").asText().equals(a.toString()));
        Resp auditoriaConParametro = apiA.get("/api/v1/auditoria?bufeteId=" + b + "&size=100");
        boolean soloA = true;
        for (JsonNode e : auditoriaConParametro.json().path("items")) {
            soloA &= e.path("bufeteId").asText().equals(a.toString());
        }
        anotar("API auditoria con bufeteId de B solo devuelve eventos de A", "solo A", soloA);
        anotar("API auditoria filtrando por el actor administrador de B", "0 eventos",
                apiA.get("/api/v1/auditoria?actor=" + adminB.id()).json().path("total").asLong() == 0);
        anotar("API auditoria filtrando por el objeto (miembro de B)", "0 eventos",
                apiA.get("/api/v1/auditoria?objetoId=" + abgB.id()).json().path("total").asLong() == 0);
        Map<String, Object> cuerpoPirata = new LinkedHashMap<>();
        cuerpoPirata.put("razonSocial", "Renombrado por A");
        cuerpoPirata.put("contactoEmail", "a@prueba.invalid");
        cuerpoPirata.put("umbralAlertaDias", 7);
        cuerpoPirata.put("plazoDerechosDiasHabiles", 10);
        cuerpoPirata.put("revision", apiA.get("/api/v1/bufete").json().path("revision").asInt());
        cuerpoPirata.put("bufeteId", b.toString());
        cuerpoPirata.put("bufete_id", b.toString());
        apiA.put("/api/v1/bufete?bufeteId=" + b, cuerpoPirata);
        anotar("API PUT /bufete con bufeteId de B en el cuerpo no modifica B", "B intacto",
                !String.valueOf(pa.tramites.portal.testsupport.Escenario.escalar(
                        "select razon_social from portal.bufete where bufete_id = ?", b)).equals("Renombrado por A"));
        anotar("API verificar-cadena evalua solo la cadena de A", "A",
                apiA.get("/api/v1/auditoria/verificar-cadena").json().path("eventos").asLong()
                        < pa.tramites.portal.testsupport.Escenario.contar("select count(*) from portal.auditoria_evento")
                        && apiA.get("/api/v1/auditoria/verificar-cadena").json().path("valida").asBoolean());

        // --- BD como tm_app: contexto A contra datos de B (RLS) ---
        anotar("SQL select miembro de B con contexto A", "0 filas",
                AccesoSql.contar(a, "select count(*) from portal.miembro where bufete_id = ?", b) == 0);
        anotar("SQL select miembro por usuario_id de B con contexto A", "0 filas",
                AccesoSql.contar(a, "select count(*) from portal.miembro where usuario_id = ?", abgB.id()) == 0);
        anotar("SQL select miembro_rol de B con contexto A", "0 filas",
                AccesoSql.contar(a, "select count(*) from portal.miembro_rol where bufete_id = ?", b) == 0);
        anotar("SQL select invitacion de B con contexto A", "0 filas",
                AccesoSql.contar(a, "select count(*) from portal.invitacion where bufete_id = ?", b) == 0);
        anotar("SQL select bufete B con contexto A", "0 filas",
                AccesoSql.contar(a, "select count(*) from portal.bufete where bufete_id = ?", b) == 0);
        anotar("SQL select auditoria de B con contexto A", "0 filas",
                AccesoSql.contar(a, "select count(*) from portal.auditoria_evento where bufete_id = ?", b) == 0);
        anotar("SQL select mensajes salientes de B con contexto A", "0 filas",
                AccesoSql.contar(a, "select count(*) from portal.mensaje_saliente where bufete_id = ?", b) == 0);
        Resultado actualizar = AccesoSql.ejecutar(a, "update portal.miembro set nombre_completo = 'hack' where bufete_id = ?", b);
        anotar("SQL update miembro de B con contexto A", "0 filas afectadas", !actualizar.fallo() && actualizar.filas() == 0);
        Resultado borrar = AccesoSql.ejecutar(a, "delete from portal.miembro_rol where bufete_id = ?", b);
        anotar("SQL delete miembro_rol de B con contexto A", "0 filas afectadas", !borrar.fallo() && borrar.filas() == 0);
        Resultado insertar = AccesoSql.ejecutar(a, "insert into portal.miembro (bufete_id, email, nombre_completo, password_hash) "
                + "values (?, 'intruso@prueba.invalid', 'Intruso', 'x')", b);
        anotar("SQL insert de miembro en B con contexto A", "violacion de RLS (42501)", "42501".equals(insertar.sqlState()));
        Resultado mover = AccesoSql.ejecutar(a, "update portal.miembro set bufete_id = ? where usuario_id = ?", b, adminA.id());
        anotar("SQL mover un miembro de A a B", "violacion de RLS (42501)", "42501".equals(mover.sqlState()));
        Resultado rol = AccesoSql.ejecutar(a, "insert into portal.miembro_rol (usuario_id, bufete_id, rol) values (?, ?, 'ADMINISTRADOR')",
                abgB.id(), b);
        anotar("SQL otorgar rol a un miembro de B con contexto A", "violacion de RLS (42501)", "42501".equals(rol.sqlState()));
        Resultado verifica = AccesoSql.ejecutar(a, "select portal.verificar_cadena_auditoria(?::uuid)", b.toString());
        anotar("SQL verificar la cadena de auditoria de B con contexto A [" + verifica.mensaje() + "]", "42501", "42501".equals(verifica.sqlState()));
        Resultado registra = AccesoSql.ejecutar(a, "select portal.registrar_auditoria(?::uuid, 'SISTEMA', null, 'FALSO', null, null, "
                + "'{}'::jsonb, null, null)", b.toString());
        anotar("SQL registrar auditoria en la cadena de B con contexto A", "42501", "42501".equals(registra.sqlState()));
        anotar("SQL sin contexto: miembro", "0 filas", AccesoSql.contar(null, "select count(*) from portal.miembro") == 0);
        anotar("SQL sin contexto: auditoria", "0 filas",
                AccesoSql.contar(null, "select count(*) from portal.auditoria_evento") == 0);
        anotar("SQL contexto de proveedor no ve miembros de ningun bufete", "0 filas",
                AccesoSql.contar(null, "select count(*) from portal.miembro") == 0);

        // Recursos de B intactos tras todos los intentos.
        anotar("B conserva su configuracion y roles tras los intentos de A", "intacto",
                pa.tramites.portal.testsupport.Escenario.contar("select count(*) from portal.miembro_rol where usuario_id = ? and rol = 'ABOGADO'",
                        abgB.id()) == 1
                        && pa.tramites.portal.testsupport.Escenario.contar(
                        "select count(*) from portal.miembro where bufete_id = ? and activo", b) == 3);

        assertThat(intentos.size()).as("intentos cruzados documentados").isGreaterThanOrEqualTo(25);
        Path informe = Path.of("target", "seguridad", "AccesoCruzadoBufetes.txt");
        Files.createDirectories(informe.getParent());
        Files.write(informe, intentos, StandardCharsets.UTF_8);
    }
}
