package pa.tramites.portal.bufete;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/** HU-157: perfil del bufete (consulta/edicion solo del administrador) y alta por el proveedor (LIC-10). */
@Tag("HU-157")
class PerfilBufeteTest extends ApiTestBase {

    private static Map<String, Object> perfil(String razon, int revision) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("razonSocial", razon);
        m.put("contactoNombre", "Contacto");
        m.put("contactoEmail", "contacto@prueba.invalid");
        m.put("contactoTelefono", "+507 123-4567");
        m.put("umbralAlertaDias", 10);
        m.put("plazoDerechosDiasHabiles", 12);
        m.put("revision", revision);
        return m;
    }

    @Test
    void cualquierIntegranteVeElPerfilDeSuBufete() {
        UUID id = escenario().crearBufete("Bufete Perfil " + UUID.randomUUID());
        Cuenta asi = escenario().crearMiembro(id, "asi", Rol.ASISTENTE);
        Resp r = sesion(asi).get("/api/v1/bufete");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json().path("id").asText()).isEqualTo(id.toString());
        assertThat(r.json().path("modo").asText()).isEqualTo("DEMOSTRACION");
        assertThat(r.json().path("umbralAlertaDias").asInt()).isEqualTo(7);
    }

    @Test
    void soloElAdministradorEditaYLaConcurrenciaEsOptimista() {
        UUID id = escenario().crearBufete("Bufete Edicion " + UUID.randomUUID());
        Cuenta admin = escenario().crearMiembro(id, "admin", Rol.ADMINISTRADOR);
        Cuenta abg = escenario().crearMiembro(id, "abg", Rol.ABOGADO);
        ApiClient api = sesion(admin);
        int revision = api.get("/api/v1/bufete").json().path("revision").asInt();

        assertThat(sesion(abg).put("/api/v1/bufete", perfil("Nuevo Nombre", revision)).status()).isEqualTo(403);

        Resp ok = api.put("/api/v1/bufete", perfil("Bufete Renombrado", revision));
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(ok.json().path("razonSocial").asText()).isEqualTo("Bufete Renombrado");
        assertThat(ok.json().path("umbralAlertaDias").asInt()).isEqualTo(10);
        assertThat(ok.json().path("revision").asInt()).isEqualTo(revision + 1);

        Resp obsoleta = api.put("/api/v1/bufete", perfil("Otro", revision));
        assertThat(obsoleta.status()).isEqualTo(409);
        assertThat(obsoleta.codigo()).isEqualTo("CONFLICTO_REVISION");
        assertThat(obsoleta.json().path("revisionVigente").asInt()).isEqualTo(revision + 1);
        assertThat(api.get("/api/v1/bufete").json().path("razonSocial").asText()).as("dato guardado intacto")
                .isEqualTo("Bufete Renombrado");

        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ? and accion = 'BUFETE_ACTUALIZADO'",
                id)).isEqualTo(1);
        // La auditoria solo guarda NOMBRES de campos, no valores.
        assertThat(Escenario.escalar("select detalle::text from portal.auditoria_evento where bufete_id = ? "
                + "and accion = 'BUFETE_ACTUALIZADO'", id).toString()).contains("razonSocial").doesNotContain("Renombrado");
    }

    @Test
    void validaCamposYIgnoraUnBufeteIdEnviadoPorElCliente() {
        UUID id = escenario().crearBufete("Bufete Valida " + UUID.randomUUID());
        UUID otro = escenario().crearBufete("Bufete Otro " + UUID.randomUUID());
        Cuenta admin = escenario().crearMiembro(id, "admin", Rol.ADMINISTRADOR);
        ApiClient api = sesion(admin);
        int revision = api.get("/api/v1/bufete").json().path("revision").asInt();

        Map<String, Object> mal = perfil("", revision);
        mal.put("umbralAlertaDias", 0);
        mal.put("contactoEmail", "no-es-correo");
        Resp r = api.put("/api/v1/bufete", mal);
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.codigo()).isEqualTo("VALIDACION");
        assertThat(r.json().path("campos").findValuesAsText("campo")).contains("razonSocial", "umbralAlertaDias",
                "contactoEmail");

        Map<String, Object> conIntruso = perfil("Solo Mi Bufete", revision);
        conIntruso.put("bufeteId", otro.toString());
        conIntruso.put("bufete_id", otro.toString());
        assertThat(api.put("/api/v1/bufete?bufeteId=" + otro, conIntruso).status()).isEqualTo(200);
        assertThat(Escenario.escalar("select razon_social from portal.bufete where bufete_id = ?", id)).isEqualTo("Solo Mi Bufete");
        assertThat(Escenario.escalar("select razon_social from portal.bufete where bufete_id = ?", otro).toString())
                .startsWith("Bufete Otro");
    }

    @Test
    void proveedorRegistraBufeteConAdministradorInicialPorInvitacion() {
        Cuenta prov = escenario().crearProveedor("prov");
        ApiClient api = sesion(prov);
        String adminEmail = "admin-" + UUID.randomUUID().toString().substring(0, 8) + "@nuevo.invalid";
        Resp r = api.post("/api/v1/proveedor/bufetes", Map.of("razonSocial", "Bufete Contratante Nuevo", "modo", "PRODUCCION",
                "adminEmail", adminEmail, "contactoEmail", "info@nuevo.invalid"));
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        String bufeteId = r.json().path("bufeteId").asText();
        String enlace = r.json().at("/invitacion/enlace").asText();
        assertThat(enlace).contains("/invitacion?token=");
        assertThat(r.json().at("/invitacion/roles/0").asText()).isEqualTo("ADMINISTRADOR");

        Resp lista = api.get("/api/v1/proveedor/bufetes");
        assertThat(lista.status()).isEqualTo(200);
        boolean aparece = false;
        for (JsonNode n : lista.json()) {
            if (n.path("id").asText().equals(bufeteId)) {
                aparece = true;
                assertThat(n.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "razonSocial", "modo", "activo",
                        "tipoOrganizacion");
                assertThat(n.path("tipoOrganizacion").asText()).as("FIRMA si se omite").isEqualTo("FIRMA");
            }
        }
        assertThat(aparece).isTrue();

        String token = enlace.substring(enlace.indexOf("token=") + 6);
        Resp acepta = cliente().post("/api/v1/invitaciones/" + token + "/aceptar",
                Map.of("nombreCompleto", "Administrador Inicial", "clave", "Clave-Inicial-Admin-77"));
        assertThat(acepta.status()).as(acepta.body()).isEqualTo(201);
        ApiClient admin = cliente();
        Resp login = admin.login(adminEmail, "Clave-Inicial-Admin-77");
        assertThat(login.status()).isEqualTo(200);
        assertThat(login.json().at("/sesion/roles/0").asText()).isEqualTo("ADMINISTRADOR");
        assertThat(admin.get("/api/v1/bufete").json().path("razonSocial").asText()).isEqualTo("Bufete Contratante Nuevo");
        assertThat(admin.get("/api/v1/equipo/miembros").json().path("total").asInt()).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ?::uuid and accion = 'BUFETE_CREADO'",
                bufeteId)).isEqualTo(1);
    }

    @Test
    void consolaDelProveedorEstaVedadaAIntegrantesDeBufete() {
        UUID id = escenario().crearBufete("Bufete Vedado " + UUID.randomUUID());
        ApiClient admin = sesion(escenario().crearMiembro(id, "admin", Rol.ADMINISTRADOR));
        assertThat(admin.get("/api/v1/proveedor/bufetes").status()).isEqualTo(403);
        assertThat(admin.post("/api/v1/proveedor/bufetes", Map.of("razonSocial", "Intruso", "modo", "PRODUCCION",
                "adminEmail", "x@prueba.invalid")).status()).isEqualTo(403);
        assertThat(Escenario.contar("select count(*) from portal.bufete where razon_social = 'Intruso'")).isZero();
        // El proveedor no tiene perfil de bufete propio.
        assertThat(sesion(escenario().crearProveedor("prov2")).get("/api/v1/bufete").status()).isEqualTo(404);
    }

    @Test
    void llamadaDirectaALaFuncionDeAltaSinContextoDeProveedorFalla() throws Exception {
        try (var c = pa.tramites.portal.testsupport.PostgresTestSupport.dataSourceApp().getConnection();
                var st = c.createStatement()) {
            c.setAutoCommit(false);
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> st.execute(
                    "select portal.fn_crear_bufete('Pirata', null, null, null, 'PRODUCCION')"))
                    .hasMessageContaining("PROHIBIDO");
            c.rollback();
        }
        assertThat(Escenario.contar("select count(*) from portal.bufete where razon_social = 'Pirata'")).isZero();
    }
}
