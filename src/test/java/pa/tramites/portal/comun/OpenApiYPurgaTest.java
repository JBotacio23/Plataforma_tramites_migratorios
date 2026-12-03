package pa.tramites.portal.comun;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pa.tramites.portal.notificaciones.infra.PurgaProgramada;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Escenario;

/** Contrato OpenAPI publicado (dev/test) y purga de enlaces cifrados vencidos (G-05, HU-123). */
@Tag("HU-123")
@Tag("HU-158")
class OpenApiYPurgaTest extends ApiTestBase {

    @Autowired
    PurgaProgramada purga;

    @Test
    void contratoOpenApiDocumentaLosEndpointsDeF2() {
        Resp r = cliente().get("/v3/api-docs");
        assertThat(r.status()).isEqualTo(200);
        var paths = r.json().path("paths");
        for (String ruta : new String[] {"/api/v1/auth/login", "/api/v1/auth/logout", "/api/v1/auth/sesion", "/api/v1/auth/csrf",
            "/api/v1/auth/clave", "/api/v1/auth/sesiones", "/api/v1/auth/sesiones/{id}", "/api/v1/auth/recuperacion/solicitar",
            "/api/v1/auth/recuperacion/restablecer", "/api/v1/bufete", "/api/v1/equipo/miembros",
            "/api/v1/equipo/invitaciones", "/api/v1/equipo/invitaciones/{id}", "/api/v1/invitaciones/{token}",
            "/api/v1/invitaciones/{token}/aceptar", "/api/v1/equipo/miembros/{id}/desactivar",
            "/api/v1/equipo/miembros/{id}/reactivar", "/api/v1/equipo/miembros/{id}/roles",
            "/api/v1/equipo/miembros/{id}/idoneidad", "/api/v1/equipo/matriz-permisos",
            "/api/v1/equipo/miembros/{id}/casos-pendientes", "/api/v1/equipo/selector",
            "/api/v1/equipo/miembros/{id}/enlace-recuperacion", "/api/v1/auditoria", "/api/v1/auditoria/verificar-cadena",
            "/api/v1/auditoria/permisos", "/api/v1/proveedor/bufetes"}) {
            assertThat(paths.has(ruta)).as(ruta).isTrue();
        }
        assertThat(r.json().at("/components/securitySchemes/sesion/name").asText()).isEqualTo("TM_SESION");
        assertThat(cliente().get("/swagger-ui/index.html").status()).isEqualTo(200);
    }

    @Test
    void contratoOpenApiDocumentaLosEndpointsDeF3YF4() {
        var paths = cliente().get("/v3/api-docs").json().path("paths");
        for (String ruta : new String[] {"/api/v1/clientes", "/api/v1/clientes/{id}", "/api/v1/clientes/duplicado",
            "/api/v1/clientes/{id}/ruex", "/api/v1/clientes/{id}/titular", "/api/v1/clientes/{id}/titularidad",
            "/api/v1/clientes/{id}/archivar", "/api/v1/clientes/{id}/reactivar", "/api/v1/clientes/{id}/delegaciones",
            "/api/v1/clientes/{id}/delegaciones/{did}", "/api/v1/admin/cartera", "/api/v1/clientes/{id}/expedientes",
            "/api/v1/expedientes", "/api/v1/expedientes/{id}", "/api/v1/expedientes/vencidos",
            "/api/v1/expedientes/{id}/responsable", "/api/v1/expedientes/{id}/revisor", "/api/v1/expedientes/{id}/vencimiento",
            "/api/v1/expedientes/{id}/asignaciones", "/api/v1/agenda", "/api/v1/agenda/citas", "/api/v1/admin/expedientes",
            "/api/v1/bufete/ajustes/alertas", "/api/v1/notificaciones", "/api/v1/notificaciones/{id}/leer",
            "/api/v1/notificaciones/leer-todas", "/api/v1/notificaciones/contadores", "/api/v1/notificaciones/stream",
            "/api/v1/catalogo/modalidades", "/api/v1/catalogo/modalidades/{id}", "/api/v1/catalogo/modalidades/{id}/versiones",
            "/api/v1/catalogo/formularios/{versionId}", "/api/v1/catalogo/nacionalidades", "/api/v1/catalogo/tipos-documento",
            "/api/v1/proveedor/catalogo/modalidades/{id}/versiones", "/api/v1/proveedor/catalogo/versiones/{id}",
            "/api/v1/proveedor/catalogo/versiones/{id}/publicar", "/api/v1/proveedor/catalogo/versiones/{id}/retirar",
            "/api/v1/proveedor/catalogo/versiones/{id}/cambios"}) {
            assertThat(paths.has(ruta)).as(ruta).isTrue();
        }
    }

    @Test
    void laPurgaDestruyeElEnlaceCifradoVencidoYConservaLosVigentes() {
        UUID b = escenario().crearBufete("Bufete Purga " + UUID.randomUUID());
        var admin = escenario().crearMiembro(b, "admin", Rol.ADMINISTRADOR);
        var api = sesion(admin);
        api.post("/api/v1/equipo/invitaciones", java.util.Map.of("email", "a-" + UUID.randomUUID() + "@prueba.invalid",
                "roles", java.util.List.of("AUDITOR")));
        api.post("/api/v1/equipo/invitaciones", java.util.Map.of("email", "b-" + UUID.randomUUID() + "@prueba.invalid",
                "roles", java.util.List.of("AUDITOR")));
        Escenario.ejecutar("update portal.mensaje_saliente set expira_en = now() - interval '1 minute' where mensaje_id = "
                + "(select mensaje_id from portal.mensaje_saliente where bufete_id = ? order by creado_en limit 1)", b);

        assertThat(purga.purgar()).isGreaterThanOrEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.mensaje_saliente where bufete_id = ? and purgado_en is not null "
                + "and octet_length(enlace_cifrado) = 0", b)).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.mensaje_saliente where bufete_id = ? and purgado_en is null "
                + "and octet_length(enlace_cifrado) > 12", b)).isEqualTo(1);
        assertThat(purga.purgar()).as("idempotente").isGreaterThanOrEqualTo(0);
    }
}
