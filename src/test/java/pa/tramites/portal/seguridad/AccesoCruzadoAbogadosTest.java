package pa.tramites.portal.seguridad;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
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
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/**
 * HU-117 (acceso cruzado de abogados del MISMO bufete), HU-112 (limitar acceso por relacion/rol) y HU-113 (permisos
 * por rol). En F2 no existen aun clientes/expedientes (F3/F4): se prueba el aislamiento entre cuentas y la matriz de
 * capacidades; la relacion titular/delegacion de cartera se prueba en F3 sobre AutorizacionRecurso.
 */
@Tag("HU-117")
@Tag("HU-112")
@Tag("HU-113")
class AccesoCruzadoAbogadosTest extends ApiTestBase {

    /** Endpoints administrativos del equipo: [metodo, ruta con {id}, cuerpo]. */
    private static final List<String[]> ADMINISTRATIVOS = List.of(
            new String[] {"GET", "/api/v1/equipo/miembros", null},
            new String[] {"GET", "/api/v1/equipo/invitaciones", null},
            new String[] {"POST", "/api/v1/equipo/invitaciones", "{\"email\":\"x@prueba.invalid\",\"roles\":[\"ABOGADO\"]}"},
            new String[] {"POST", "/api/v1/equipo/miembros/{id}/desactivar", null},
            new String[] {"POST", "/api/v1/equipo/miembros/{id}/reactivar", null},
            new String[] {"PUT", "/api/v1/equipo/miembros/{id}/roles", "{\"roles\":[\"ADMINISTRADOR\"],\"revision\":1}"},
            new String[] {"PATCH", "/api/v1/equipo/miembros/{id}/idoneidad", "{}"},
            new String[] {"POST", "/api/v1/equipo/miembros/{id}/enlace-recuperacion", null},
            new String[] {"PUT", "/api/v1/bufete", "{\"razonSocial\":\"Hack\",\"umbralAlertaDias\":7,"
                    + "\"plazoDerechosDiasHabiles\":10,\"revision\":1}"},
            new String[] {"GET", "/api/v1/proveedor/bufetes", null});

    private final List<String> intentos = new ArrayList<>();

    @Test
    void abogadoNoLlegaALasCuentasSesionesNiAdministracionDeSuColega() throws IOException {
        UUID b = escenario().crearBufete("Bufete Colegas " + UUID.randomUUID());
        Cuenta admin = escenario().crearMiembro(b, "admin", Rol.ADMINISTRADOR);
        Cuenta abg1 = escenario().crearMiembro(b, "abg1", Rol.ABOGADO);
        Cuenta abg2 = escenario().crearMiembro(b, "abg2", Rol.ABOGADO);
        ApiClient api1 = sesion(abg1);
        ApiClient api2 = sesion(abg2);
        String sesion2 = api2.get("/api/v1/auth/sesiones").json().get(0).path("id").asText();

        // abogado1 intenta cerrar la sesion de abogado2 y ve solo las suyas.
        Resp cerrarAjena = api1.delete("/api/v1/auth/sesiones/" + sesion2);
        registrar("abogado1 cierra la sesion de abogado2 (id opaco)", cerrarAjena.status() == 404);
        registrar("abogado1 lista solo su sesion",
                api1.get("/api/v1/auth/sesiones").json().size() == 1
                        && !api1.get("/api/v1/auth/sesiones").body().contains(sesion2));
        registrar("la sesion de abogado2 sigue activa", api2.get("/api/v1/auth/sesion").status() == 200);
        registrar("abogado1 ve su propio contexto, no el de abogado2",
                api1.get("/api/v1/auth/sesion").json().path("usuarioId").asText().equals(abg1.id().toString()));

        // Endpoints administrativos sobre el colega: 403 (el rol no concede la capacidad), nunca datos ni efectos.
        for (String[] ep : ADMINISTRATIVOS) {
            Resp r = api1.enviar(ep[0], ep[1].replace("{id}", abg2.id().toString()), ep[2], true, Map.of());
            registrar("abogado1 " + ep[0] + " " + ep[1] + " sobre abogado2", r.status() == 403 || r.status() == 404);
            assertThat(r.status()).as("%s %s", ep[0], ep[1]).isEqualTo(403);
            assertThat(r.body()).doesNotContain(abg2.email());
        }

        // Escalada de privilegios por mass assignment / auto-asignacion.
        Resp escalar = api1.put("/api/v1/equipo/miembros/" + abg1.id() + "/roles",
                Map.of("roles", List.of("ADMINISTRADOR", "ABOGADO"), "revision", 1));
        registrar("abogado1 se autoasigna ADMINISTRADOR", escalar.status() == 403);
        assertThat(Escenario.contar("select count(*) from portal.miembro_rol where usuario_id = ? and rol = 'ADMINISTRADOR'",
                abg1.id())).isZero();
        Resp masivo = api1.post("/api/v1/auth/clave", "{\"claveActual\":\"x\",\"claveNueva\":\"y\",\"roles\":[\"ADMINISTRADOR\"],"
                + "\"usuarioId\":\"" + abg2.id() + "\"}");
        registrar("cambio de clave con usuarioId ajeno en el cuerpo no afecta a abogado2", masivo.status() == 422);
        assertThat(cliente().login(abg2.email(), abg2.clave()).status()).isEqualTo(200);

        // La bitacora es solo de administracion/auditoria.
        registrar("abogado1 lee la auditoria del bufete", api1.get("/api/v1/auditoria").status() == 403);
        registrar("abogado1 verifica la cadena de auditoria", api1.get("/api/v1/auditoria/verificar-cadena").status() == 403);
        registrar("abogado1 consulta los cambios de permisos", api1.get("/api/v1/auditoria/permisos").status() == 403);

        // Lo unico que ve del equipo: selector minimo (id y nombre), sin correos.
        Resp selector = api1.get("/api/v1/equipo/selector?rol=ABOGADO");
        registrar("abogado1 solo obtiene id y nombre de candidatos",
                selector.status() == 200 && !selector.body().contains("@") && !selector.body().contains(admin.email()));
        assertThat(intentos.size()).as("intentos cruzados documentados").isGreaterThanOrEqualTo(15);
        documentar("AccesoCruzadoAbogados");
    }

    @Test
    void ningunRolSinCapacidadAdministraElEquipoNiLaAuditoria() throws IOException {
        UUID b = escenario().crearBufete("Bufete Roles " + UUID.randomUUID());
        Cuenta objetivo = escenario().crearMiembro(b, "objetivo", Rol.ABOGADO);
        Map<String, Cuenta> cuentas = Map.of(
                "ASISTENTE", escenario().crearMiembro(b, "asi", Rol.ASISTENTE),
                "REVISOR", escenario().crearMiembro(b, "rev", Rol.ABOGADO, Rol.REVISOR),
                "AUDITOR", escenario().crearMiembro(b, "aud", Rol.AUDITOR),
                "PROVEEDOR", escenario().crearProveedor("prov"));
        for (Map.Entry<String, Cuenta> e : cuentas.entrySet()) {
            ApiClient api = sesion(e.getValue());
            for (String[] ep : ADMINISTRATIVOS) {
                Resp r = api.enviar(ep[0], ep[1].replace("{id}", objetivo.id().toString()), ep[2], true, Map.of());
                boolean permitido = ep[1].equals("/api/v1/proveedor/bufetes") && e.getKey().equals("PROVEEDOR");
                registrar(e.getKey() + " " + ep[0] + " " + ep[1], permitido ? r.status() == 200 : r.status() == 403);
            }
        }
        assertThat(intentos.size()).isGreaterThanOrEqualTo(25);
        // El objetivo no cambio y no se generaron tokens ni invitaciones.
        assertThat(Escenario.contar("select count(*) from portal.miembro where usuario_id = ? and activo and revision = 1", objetivo.id()))
                .isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.recuperacion_token where sujeto_id = ?", objetivo.id())).isZero();
        assertThat(Escenario.contar("select count(*) from portal.invitacion where bufete_id = ?", b)).isZero();
        documentar("AccesoCruzadoRoles");
    }

    @Test
    void auditorYAdministradorLeenAuditoriaPeroAdministradorNoObtieneAccesoPorRolALaCartera() {
        UUID b = escenario().crearBufete("Bufete Admin " + UUID.randomUUID());
        Cuenta admin = escenario().crearMiembro(b, "admin", Rol.ADMINISTRADOR);
        Cuenta aud = escenario().crearMiembro(b, "aud", Rol.AUDITOR);
        JsonNode sesionAdmin = sesion(admin).get("/api/v1/auth/sesion").json();
        JsonNode sesionAud = sesion(aud).get("/api/v1/auth/sesion").json();
        // G-16: el administrador solo tiene cartera acotada (A) y NO acceso ordinario (P) a expedientes; el auditor tampoco.
        assertThat(sesionAdmin.at("/permisos/CONSULTAR_CARTERA").asText()).isEqualTo("A");
        assertThat(sesionAdmin.at("/permisos/PREPARAR_BORRADOR").asText()).isEqualTo("C");
        assertThat(sesionAdmin.at("/permisos").has("CREAR_EXPEDIENTE")).isFalse();
        assertThat(sesionAdmin.at("/permisos").has("CREAR_CORREGIR_CLIENTE")).isFalse();
        assertThat(sesionAud.at("/permisos/REPORTES").asText()).isEqualTo("A");
        assertThat(sesionAud.at("/permisos").has("PREPARAR_BORRADOR")).isFalse();
        assertThat(sesionAud.at("/permisos").has("GESTIONAR_EQUIPO")).isFalse();
    }

    private void registrar(String descripcion, boolean cumple) {
        intentos.add(String.format("%02d. %s -> %s", intentos.size() + 1, descripcion, cumple ? "OK" : "FALLO"));
        assertThat(cumple).as(descripcion).isTrue();
    }

    private void documentar(String nombre) throws IOException {
        Path informe = Path.of("target", "seguridad", nombre + ".txt");
        Files.createDirectories(informe.getParent());
        Files.write(informe, intentos, StandardCharsets.UTF_8);
    }
}
