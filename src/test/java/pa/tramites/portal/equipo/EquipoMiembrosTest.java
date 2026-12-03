package pa.tramites.portal.equipo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.List;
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

/** HU-159 (desactivar), HU-160 (roles), HU-113 (matriz), HU-010-idoneidad (EQP-12), HU-118 (eventos de permisos). */
@Tag("HU-159")
@Tag("HU-160")
@Tag("HU-113")
class EquipoMiembrosTest extends ApiTestBase {

    private record Bufete(UUID id, Cuenta admin, ApiClient api) { }

    private Bufete nuevoBufete() {
        UUID id = escenario().crearBufete("Bufete Equipo " + UUID.randomUUID());
        Cuenta admin = escenario().crearMiembro(id, "admin", Rol.ADMINISTRADOR);
        return new Bufete(id, admin, sesion(admin));
    }

    @Test
    void administradorListaPersonalConRolesSinDatosSensibles() {
        Bufete b = nuevoBufete();
        Cuenta abg = escenario().crearMiembro(b.id(), "abg", Rol.ABOGADO, Rol.REVISOR);
        Resp r = b.api().get("/api/v1/equipo/miembros?size=50");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json().path("total").asLong()).isEqualTo(2);
        JsonNode fila = null;
        for (JsonNode n : r.json().path("items")) {
            if (n.path("id").asText().equals(abg.id().toString())) {
                fila = n;
            }
        }
        assertThat(fila).isNotNull();
        assertThat(fila.path("roles").toString()).contains("ABOGADO").contains("REVISOR");
        assertThat(fila.path("activo").asBoolean()).isTrue();
        assertThat(r.body()).doesNotContain("password").doesNotContain("argon2").doesNotContain("hash")
                .doesNotContain("mfaSecreto");
    }

    @Test
    void desactivarCierraSesionesImpideIngresoYReactivarLoRestablece() {
        Bufete b = nuevoBufete();
        Cuenta abg = escenario().crearMiembro(b.id(), "abg", Rol.ABOGADO);
        ApiClient sesionAbg = sesion(abg);
        assertThat(sesionAbg.get("/api/v1/auth/sesion").status()).isEqualTo(200);

        Resp d = b.api().post("/api/v1/equipo/miembros/" + abg.id() + "/desactivar", Map.of("motivo", "Salio del bufete"));
        assertThat(d.status()).as(d.body()).isEqualTo(200);
        assertThat(d.json().path("activo").asBoolean(true)).isFalse();
        assertThat(sesionAbg.get("/api/v1/auth/sesion").status()).as("la sesion activa se cierra de inmediato").isEqualTo(401);
        assertThat(cliente().login(abg.email(), abg.clave()).status()).isEqualTo(401);
        // Idempotente.
        assertThat(b.api().post("/api/v1/equipo/miembros/" + abg.id() + "/desactivar", null).status()).isEqualTo(200);
        // Sus casos se conservan: el registro sigue (no se borra).
        assertThat(Escenario.contar("select count(*) from portal.miembro where usuario_id = ?", abg.id())).isEqualTo(1);

        Resp rea = b.api().post("/api/v1/equipo/miembros/" + abg.id() + "/reactivar", null);
        assertThat(rea.status()).isEqualTo(200);
        assertThat(rea.json().path("activo").asBoolean()).isTrue();
        assertThat(cliente().login(abg.email(), abg.clave()).status()).isEqualTo(200);
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ? and accion in "
                + "('MIEMBRO_DESACTIVADO','MIEMBRO_REACTIVADO')", b.id())).isEqualTo(2);
    }

    @Test
    void noSePuedeDesactivarUnoMismo() {
        Bufete b = nuevoBufete();
        escenario().crearMiembro(b.id(), "admin2", Rol.ADMINISTRADOR);
        Resp r = b.api().post("/api/v1/equipo/miembros/" + b.admin().id() + "/desactivar", null);
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.codigo()).isEqualTo("AUTODESACTIVACION_PROHIBIDA");
    }

    @Test
    void casosPendientesDeUnMiembroSinCasosSeInformanVacios() {
        Bufete b = nuevoBufete();
        Cuenta abg = escenario().crearMiembro(b.id(), "abg", Rol.ABOGADO);
        Resp r = b.api().get("/api/v1/equipo/miembros/" + abg.id() + "/casos-pendientes");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json().path("total").asInt(-1)).isZero();
        assertThat(r.json().path("clientes")).isEmpty();
        assertThat(b.api().get("/api/v1/equipo/miembros/" + UUID.randomUUID() + "/casos-pendientes").status()).isEqualTo(404);
    }

    @Test
    void cambiarRolesAplicaReglasRevisionYCierraSesiones() {
        Bufete b = nuevoBufete();
        Cuenta abg = escenario().crearMiembro(b.id(), "abg", Rol.ABOGADO);
        ApiClient sesionAbg = sesion(abg);
        int revision = revisionDe(b.api(), abg.id());

        Resp ok = b.api().put("/api/v1/equipo/miembros/" + abg.id() + "/roles",
                Map.of("roles", List.of("ABOGADO", "REVISOR"), "revision", revision));
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(ok.json().path("roles").toString()).contains("REVISOR");
        assertThat(ok.json().path("revision").asInt()).isEqualTo(revision + 1);
        assertThat(sesionAbg.get("/api/v1/auth/sesion").status()).as("los roles viajan en sesion: se cierra").isEqualTo(401);
        assertThat(cliente().login(abg.email(), abg.clave()).json().at("/sesion/roles").toString()).contains("REVISOR");

        Resp obsoleta = b.api().put("/api/v1/equipo/miembros/" + abg.id() + "/roles",
                Map.of("roles", List.of("ABOGADO"), "revision", revision));
        assertThat(obsoleta.status()).isEqualTo(409);
        assertThat(obsoleta.codigo()).isEqualTo("CONFLICTO_REVISION");
        assertThat(obsoleta.json().path("revisionVigente").asInt()).isEqualTo(revision + 1);

        for (List<String> invalidos : List.of(List.of("REVISOR"), List.of("ASISTENTE", "REVISOR"),
                List.of("AUDITOR", "ABOGADO"), List.of("PROVEEDOR"))) {
            Resp r = b.api().put("/api/v1/equipo/miembros/" + abg.id() + "/roles",
                    Map.of("roles", invalidos, "revision", revision + 1));
            assertThat(r.status()).as("roles %s", invalidos).isEqualTo(422);
            assertThat(r.codigo()).isEqualTo("ROLES_INVALIDOS");
        }
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ? and accion = 'ROLES_CAMBIADOS' "
                + "and objeto_id = ?", b.id(), abg.id())).isEqualTo(1);
    }

    @Test
    void ultimoAdministradorNoSePuedeQuitarNiDesactivar() {
        Bufete b = nuevoBufete();
        Cuenta otro = escenario().crearMiembro(b.id(), "admin2", Rol.ADMINISTRADOR);
        ApiClient apiOtro = sesion(otro);

        // El primer admin degrada a un abogado: aun queda 'otro'.
        int rev = revisionDe(b.api(), otro.id());
        Resp quitar = b.api().put("/api/v1/equipo/miembros/" + otro.id() + "/roles",
                Map.of("roles", List.of("ABOGADO"), "revision", rev));
        assertThat(quitar.status()).as(quitar.body()).isEqualTo(200);
        assertThat(apiOtro.get("/api/v1/equipo/miembros").status()).as("sesion de 'otro' cerrada").isEqualTo(401);

        // Ya solo queda b.admin(): no puede quitarse el rol ni desactivarse.
        int revAdmin = revisionDe(b.api(), b.admin().id());
        Resp ultimo = b.api().put("/api/v1/equipo/miembros/" + b.admin().id() + "/roles",
                Map.of("roles", List.of("ABOGADO"), "revision", revAdmin));
        assertThat(ultimo.status()).isEqualTo(409);
        assertThat(ultimo.codigo()).isEqualTo("ULTIMO_ADMINISTRADOR");
        // Desactivar a otro con rol admin sigue bloqueado por el unico admin; probamos con el propio flujo.
        Cuenta tercero = escenario().crearMiembro(b.id(), "admin3", Rol.ADMINISTRADOR);
        Resp ok = b.api().post("/api/v1/equipo/miembros/" + tercero.id() + "/desactivar", null);
        assertThat(ok.status()).as("hay otro administrador activo: se permite").isEqualTo(200);
    }

    private int revisionDe(ApiClient api, UUID id) {
        for (JsonNode n : api.get("/api/v1/equipo/miembros?size=100").json().path("items")) {
            if (n.path("id").asText().equals(id.toString())) {
                return n.path("revision").asInt();
            }
        }
        throw new IllegalStateException("miembro no encontrado");
    }

    @Test
    void idoneidadSeRegistraSoloParaAbogadosYConVigenciaFutura() {
        Bufete b = nuevoBufete();
        Cuenta abg = escenario().crearMiembro(b.id(), "abg", Rol.ABOGADO);
        Cuenta asi = escenario().crearMiembro(b.id(), "asi", Rol.ASISTENTE);
        String futura = LocalDate.now().plusMonths(6).toString();

        Resp ok = b.api().patch("/api/v1/equipo/miembros/" + abg.id() + "/idoneidad",
                Map.of("referencia", "Idoneidad N.o 12345 (Corte Suprema)", "vigenteHasta", futura));
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(ok.json().path("idoneidadVigente").asBoolean()).isTrue();
        assertThat(ok.json().path("idoneidadRef").asText()).contains("12345");

        assertThat(b.api().patch("/api/v1/equipo/miembros/" + asi.id() + "/idoneidad",
                Map.of("referencia", "X", "vigenteHasta", futura)).codigo()).isEqualTo("IDONEIDAD_SOLO_ABOGADO");
        assertThat(b.api().patch("/api/v1/equipo/miembros/" + abg.id() + "/idoneidad",
                Map.of("referencia", "X", "vigenteHasta", LocalDate.now().minusDays(1).toString())).codigo())
                .isEqualTo("IDONEIDAD_VENCIDA");
        assertThat(b.api().patch("/api/v1/equipo/miembros/" + abg.id() + "/idoneidad", Map.of("referencia", "Solo fuente"))
                .codigo()).isEqualTo("IDONEIDAD_INCOMPLETA");

        Resp limpiar = b.api().patch("/api/v1/equipo/miembros/" + abg.id() + "/idoneidad", "{}");
        assertThat(limpiar.status()).isEqualTo(200);
        assertThat(limpiar.json().path("idoneidadVigente").asBoolean(true)).isFalse();
    }

    @Test
    void selectorEntregaSoloIdYNombreDeActivosDelPropioBufete() {
        Bufete b = nuevoBufete();
        Cuenta abg = escenario().crearMiembro(b.id(), "abg", Rol.ABOGADO);
        Cuenta inactivo = escenario().crearMiembro(b.id(), "inactivo", Rol.ABOGADO);
        Escenario.ejecutar("update portal.miembro set activo = false where usuario_id = ?", inactivo.id());
        Cuenta ajeno = escenario().crearMiembro(escenario().crearBufete("Ajeno " + UUID.randomUUID()), "ajeno", Rol.ABOGADO);

        ApiClient asistente = sesion(escenario().crearMiembro(b.id(), "asi", Rol.ASISTENTE));
        Resp r = asistente.get("/api/v1/equipo/selector?rol=ABOGADO");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body()).contains(abg.id().toString()).doesNotContain(inactivo.id().toString())
                .doesNotContain(ajeno.id().toString()).doesNotContain("@").doesNotContain("email");
        assertThat(r.json().get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("id", "nombre");
        assertThat(asistente.get("/api/v1/equipo/selector?rol=SOCIO").status()).isEqualTo(400);
    }

    @Test
    void matrizDePermisosSeEntregaSinSocioAAutenticados() {
        Bufete b = nuevoBufete();
        Resp r = sesion(escenario().crearMiembro(b.id(), "aud", Rol.AUDITOR)).get("/api/v1/equipo/matriz-permisos");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json().path("roles")).hasSize(6);
        assertThat(r.json().path("operaciones")).hasSize(20);
        assertThat(r.body()).doesNotContain("SOCIO").doesNotContain("socio");
        assertThat(r.json().at("/operaciones/12/permiso").asText()).isEqualTo("GESTIONAR_EQUIPO");
        assertThat(r.json().at("/operaciones/12/niveles/ADMINISTRADOR").asText()).isEqualTo("P");
        assertThat(cliente().get("/api/v1/equipo/matriz-permisos").status()).isEqualTo(401);
    }

    @Test
    void auditoriaDePermisosRegistraActorObjetivoYMomentoSinContrasenas() {
        Bufete b = nuevoBufete();
        Cuenta abg = escenario().crearMiembro(b.id(), "abg", Rol.ABOGADO);
        b.api().post("/api/v1/equipo/miembros/" + abg.id() + "/desactivar", Map.of("motivo", "prueba"));
        Resp r = b.api().get("/api/v1/auditoria/permisos");
        assertThat(r.status()).isEqualTo(200);
        JsonNode primero = r.json().path("items").get(0);
        assertThat(primero.path("accion").asText()).isEqualTo("MIEMBRO_DESACTIVADO");
        assertThat(primero.path("actorId").asText()).isEqualTo(b.admin().id().toString());
        assertThat(primero.path("objetoId").asText()).isEqualTo(abg.id().toString());
        assertThat(primero.path("ocurridoEn").asText()).isNotBlank();
        assertThat(r.body().toLowerCase()).doesNotContain("password").doesNotContain("clave");
    }
}
