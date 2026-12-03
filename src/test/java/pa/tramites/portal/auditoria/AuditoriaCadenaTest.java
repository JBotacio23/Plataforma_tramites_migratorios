package pa.tramites.portal.auditoria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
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
import pa.tramites.portal.testsupport.PostgresTestSupport;

/** HU-118: auditoria append-only con hash encadenado; la verificacion detecta manipulacion; sin secretos en el detalle. */
@Tag("HU-118")
class AuditoriaCadenaTest extends ApiTestBase {

    private record Bufete(UUID id, Cuenta admin, ApiClient api) { }

    private Bufete bufete() {
        UUID id = escenario().crearBufete("Bufete Auditoria " + UUID.randomUUID());
        Cuenta admin = escenario().crearMiembro(id, "admin", Rol.ADMINISTRADOR);
        return new Bufete(id, admin, sesion(admin));
    }

    private void generarEventos(Bufete b) {
        Cuenta abg = escenario().crearMiembro(b.id(), "abg", Rol.ABOGADO);
        b.api().post("/api/v1/equipo/miembros/" + abg.id() + "/desactivar", Map.of("motivo", "uno"));
        b.api().post("/api/v1/equipo/miembros/" + abg.id() + "/reactivar", null);
        b.api().post("/api/v1/equipo/invitaciones", Map.of("email", "x-" + UUID.randomUUID() + "@prueba.invalid",
                "roles", java.util.List.of("AUDITOR")));
    }

    @Test
    void cadenaIntegraSeVerificaYCadaEventoEncadenaConElAnterior() {
        Bufete b = bufete();
        generarEventos(b);
        Resp v = b.api().get("/api/v1/auditoria/verificar-cadena");
        assertThat(v.status()).isEqualTo(200);
        assertThat(v.json().path("valida").asBoolean()).isTrue();
        assertThat(v.json().path("eventos").asLong()).isGreaterThanOrEqualTo(4);
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento e where bufete_id = ? and hash_previo is not null "
                + "and hash_previo <> (select p.hash from portal.auditoria_evento p where p.bufete_id = e.bufete_id "
                + "and p.evento_id < e.evento_id order by p.evento_id desc limit 1)", b.id())).isZero();
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ? and hash_previo is null", b.id()))
                .as("solo el primer evento no tiene previo").isEqualTo(1);
    }

    @Test
    void laVerificacionDetectaManipulacionDeUnEventoYDeUnaBajaIntermedia() throws SQLException {
        Bufete b = bufete();
        generarEventos(b);
        long medio = (Long) Escenario.escalar("select evento_id from portal.auditoria_evento where bufete_id = ? "
                + "order by evento_id offset 1 limit 1", b.id());
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection(); Statement st = c.createStatement()) {
            // Manipulacion simulada por alguien con acceso total: desactiva el trigger, altera y lo reactiva.
            st.execute("alter table portal.auditoria_evento disable trigger tg_auditoria_append_only");
            st.execute("update portal.auditoria_evento set accion = 'EVENTO_MANIPULADO' where evento_id = " + medio);
            st.execute("alter table portal.auditoria_evento enable trigger tg_auditoria_append_only");
        }
        Resp v = b.api().get("/api/v1/auditoria/verificar-cadena");
        assertThat(v.json().path("valida").asBoolean(true)).isFalse();
        assertThat(v.json().path("primeraRuptura").asLong()).isEqualTo(medio);

        // Otro bufete no se ve afectado por la manipulacion.
        Bufete otro = bufete();
        generarEventos(otro);
        assertThat(otro.api().get("/api/v1/auditoria/verificar-cadena").json().path("valida").asBoolean()).isTrue();
    }

    @Test
    void borrarUnEventoIntermedioRompeLaCadena() throws SQLException {
        Bufete b = bufete();
        generarEventos(b);
        long medio = (Long) Escenario.escalar("select evento_id from portal.auditoria_evento where bufete_id = ? "
                + "order by evento_id offset 1 limit 1", b.id());
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection(); Statement st = c.createStatement()) {
            st.execute("alter table portal.auditoria_evento disable trigger tg_auditoria_append_only");
            st.execute("delete from portal.auditoria_evento where evento_id = " + medio);
            st.execute("alter table portal.auditoria_evento enable trigger tg_auditoria_append_only");
        }
        assertThat(b.api().get("/api/v1/auditoria/verificar-cadena").json().path("valida").asBoolean(true)).isFalse();
    }

    @Test
    void tablaEsSoloAnexadoParaTodos() throws SQLException {
        Bufete b = bufete();
        generarEventos(b);
        try (Connection owner = PostgresTestSupport.dataSourceOwner().getConnection(); Statement st = owner.createStatement()) {
            assertThatThrownBy(() -> st.execute("update portal.auditoria_evento set accion = 'X'"))
                    .hasMessageContaining("solo anexado");
            assertThatThrownBy(() -> st.execute("delete from portal.auditoria_evento"))
                    .hasMessageContaining("solo anexado");
            assertThatThrownBy(() -> st.execute("truncate portal.auditoria_evento")).hasMessageContaining("solo anexado");
        }
        try (Connection app = PostgresTestSupport.dataSourceApp().getConnection(); Statement st = app.createStatement()) {
            assertThatThrownBy(() -> st.execute("insert into portal.auditoria_evento(actor_tipo, accion, hash) "
                    + "values ('SISTEMA', 'FALSO', '\\x00'::bytea)")).hasMessageContaining("permission denied");
            assertThatThrownBy(() -> st.execute("update portal.auditoria_evento set accion = 'X'"))
                    .hasMessageContaining("permission denied");
            assertThatThrownBy(() -> st.execute("delete from portal.auditoria_evento")).hasMessageContaining("permission denied");
        }
    }

    @Test
    void laFuncionDescartaClavesSensiblesDelDetalleYNoAuditaBufetesAjenos() throws SQLException {
        Bufete b = bufete();
        Bufete otro = bufete();
        // Transaccion 1 (se confirma): detalle con claves sensibles -> se descartan; contexto solo local a la transaccion.
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection()) {
            c.setAutoCommit(false);
            fijarContexto(c, b.id());
            try (var ps = c.prepareStatement("select portal.registrar_auditoria(?::uuid, 'SISTEMA', null, 'PRUEBA2', 'X', null, "
                    + "'{\"password\":\"abc\",\"clave\":\"abc\",\"token\":\"abc\",\"pasaporte\":\"P123\",\"nota\":\"ok\"}'::jsonb, "
                    + "null, null)")) {
                ps.setString(1, b.id().toString());
                ps.execute();
            }
            c.commit();
        }
        // Transaccion 2 (se revierte): con contexto del bufete b no se puede auditar el bufete otro.
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection()) {
            c.setAutoCommit(false);
            fijarContexto(c, b.id());
            try (var ps = c.prepareStatement("select portal.registrar_auditoria(?::uuid, 'SISTEMA', null, 'AJENO', 'X', null, "
                    + "'{}'::jsonb, null, null)")) {
                ps.setString(1, otro.id().toString());
                assertThatThrownBy(ps::execute).hasMessageContaining("no coincide con el contexto");
            }
            c.rollback();
        }
        String detalle = String.valueOf(Escenario.escalar("select detalle::text from portal.auditoria_evento "
                + "where bufete_id = ? and accion = 'PRUEBA2'", b.id()));
        assertThat(detalle).contains("nota").doesNotContain("password").doesNotContain("clave").doesNotContain("token")
                .doesNotContain("pasaporte").doesNotContain("P123");
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ? and accion = 'AJENO'",
                otro.id())).isZero();
    }

    private static void fijarContexto(Connection c, UUID bufete) throws SQLException {
        try (var ps = c.prepareStatement("select set_config('app.bufete_id', ?, true)")) {
            ps.setString(1, bufete.toString());
            ps.execute();
        }
    }

    @Test
    void consultaFiltraPorAccionActorYRangoYPagina() {
        Bufete b = bufete();
        generarEventos(b);
        Resp porAccion = b.api().get("/api/v1/auditoria?accion=MIEMBRO_DESACTIVADO");
        assertThat(porAccion.status()).isEqualTo(200);
        assertThat(porAccion.json().path("total").asLong()).isEqualTo(1);
        assertThat(b.api().get("/api/v1/auditoria?actor=" + b.admin().id() + "&size=2").json().path("items")).hasSize(2);
        assertThat(b.api().get("/api/v1/auditoria?desde=2999-01-01T00:00:00Z").json().path("total").asLong()).isZero();
        assertThat(b.api().get("/api/v1/auditoria?accion=drop%20table").status()).as("filtro no valido").isEqualTo(422);
        assertThat(b.api().get("/api/v1/auditoria?accion=X%27%20OR%20%271%27=%271").status()).isEqualTo(422);
    }

    @Test
    void accesoDenegadoQuedaAuditado() {
        Bufete b = bufete();
        Cuenta abg = escenario().crearMiembro(b.id(), "abg", Rol.ABOGADO);
        ApiClient api = sesion(abg);
        assertThat(api.get("/api/v1/equipo/miembros").status()).isEqualTo(403);
        assertThat(api.get("/api/v1/auditoria").status()).isEqualTo(403);
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ? and accion = 'ACCESO_DENEGADO' "
                + "and actor_id = ?", b.id(), abg.id())).isEqualTo(2);
        assertThat(b.api().get("/api/v1/auditoria?accion=ACCESO_DENEGADO").json().path("total").asLong()).isEqualTo(2);
    }

    @Test
    void auditorLeeYAdministradorTambienPeroNoElAbogado() {
        Bufete b = bufete();
        ApiClient auditor = sesion(escenario().crearMiembro(b.id(), "aud", Rol.AUDITOR));
        assertThat(auditor.get("/api/v1/auditoria").status()).isEqualTo(200);
        assertThat(auditor.get("/api/v1/auditoria/verificar-cadena").status()).isEqualTo(200);
        assertThat(auditor.get("/api/v1/equipo/miembros").status()).isEqualTo(403);
        assertThat(sesion(escenario().crearMiembro(b.id(), "asi", Rol.ASISTENTE)).get("/api/v1/auditoria").status()).isEqualTo(403);
    }
}
