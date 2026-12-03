package pa.tramites.portal.seguridad;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.PostgresTestSupport;

/** HU-114/115/110: RLS ENABLE+FORCE en toda tabla con bufete_id, privilegios minimos de tm_app y contexto no filtrable. */
@Tag("HU-114")
@Tag("HU-115")
@Tag("HU-110")
class AislamientoRlsTest {

    private static UUID bufete;

    @BeforeAll
    static void datos() {
        Escenario e = new Escenario(new Argon2PasswordEncoder(16, 32, 1, 1024, 1));
        bufete = e.crearBufete("RLS " + UUID.randomUUID());
        e.crearMiembro(bufete, "admin", Rol.ADMINISTRADOR);
    }

    private static List<String> columna(String sql, Object... params) throws SQLException {
        List<String> r = new ArrayList<>();
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    r.add(rs.getString(1));
                }
            }
        }
        return r;
    }

    @Test
    void todaTablaConBufeteIdTieneRlsHabilitadoYForzado() throws SQLException {
        List<String> sinRls = columna("""
                select n.nspname || '.' || c.relname
                  from pg_class c join pg_namespace n on n.oid = c.relnamespace
                  join pg_attribute a on a.attrelid = c.oid and a.attname = 'bufete_id' and not a.attisdropped
                 where c.relkind in ('r', 'p') and n.nspname in ('portal', 'catalogo')
                   and not (c.relrowsecurity and c.relforcerowsecurity)""");
        assertThat(sinRls).as("tablas con bufete_id sin RLS ENABLE+FORCE").isEmpty();
        List<String> conRls = columna("""
                select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace
                 where n.nspname = 'portal' and c.relkind = 'r' and c.relforcerowsecurity order by 1""");
        assertThat(conRls).contains("bufete", "miembro", "miembro_rol", "invitacion", "mensaje_saliente",
                "auditoria_evento", "proveedor_usuario", "cliente", "cliente_cambio", "asignacion_historial", "delegacion",
                "expediente", "expediente_version", "expediente_version_preparador", "expediente_hito",
                "requisito_expediente", "expediente_secuencia", "notificacion");
    }

    @Test
    void sinContextoLasTablasDelBufeteNoDevuelvenFilas() {
        for (String tabla : List.of("bufete", "miembro", "miembro_rol", "invitacion", "mensaje_saliente", "auditoria_evento",
                "proveedor_usuario", "cliente", "cliente_cambio", "asignacion_historial", "delegacion", "expediente",
                "expediente_version", "expediente_version_preparador", "expediente_hito", "requisito_expediente",
                "expediente_secuencia", "notificacion")) {
            assertThat(AccesoSql.contar(null, "select count(*) from portal." + tabla)).as(tabla).isZero();
        }
        assertThat(AccesoSql.contar(bufete, "select count(*) from portal.miembro")).as("con contexto sí ve las propias").isEqualTo(1);
    }

    @Test
    void elContextoNoSeFiltraEntreTransaccionesDelPool() throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceApp().getConnection()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement("select set_config('app.bufete_id', ?, true)")) {
                ps.setString(1, bufete.toString());
                ps.execute();
            }
            try (PreparedStatement ps = c.prepareStatement("select count(*) from portal.miembro"); ResultSet rs = ps.executeQuery()) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(1);
            }
            c.commit();
            // Misma conexion, nueva transaccion: el contexto local desaparecio.
            try (PreparedStatement ps = c.prepareStatement("select count(*) from portal.miembro"); ResultSet rs = ps.executeQuery()) {
                rs.next();
                assertThat(rs.getInt(1)).isZero();
            }
            c.commit();
        }
    }

    @Test
    void privilegiosMinimosDeTmApp() throws SQLException {
        // Sin DELETE salvo las tablas permitidas; sin UPDATE/DELETE en append-only; sin INSERT directo en auditoria.
        assertThat(tiene("portal.miembro", "DELETE")).isFalse();
        assertThat(tiene("portal.bufete", "INSERT")).as("el alta de bufete pasa por fn_crear_bufete").isFalse();
        assertThat(tiene("portal.bufete", "DELETE")).isFalse();
        assertThat(tiene("portal.auditoria_evento", "INSERT")).isFalse();
        assertThat(tiene("portal.auditoria_evento", "UPDATE")).isFalse();
        assertThat(tiene("portal.auditoria_evento", "DELETE")).isFalse();
        assertThat(tiene("portal.auditoria_evento", "TRUNCATE")).isFalse();
        assertThat(tiene("portal.intento_login", "UPDATE")).isFalse();
        assertThat(tiene("portal.recuperacion_token", "UPDATE")).as("el consumo pasa por fn_consumir_recuperacion").isFalse();
        assertThat(tiene("portal.miembro", "TRUNCATE")).isFalse();
        assertThat(tiene("catalogo.plan_licencia", "DELETE")).isFalse();
        assertThat(tiene("portal.invitacion", "DELETE")).isTrue();
        assertThat(tiene("portal.spring_session", "DELETE")).isTrue();
        // F3/F4: cartera y expedientes sin DELETE; historiales y bitacoras de solo anexado; avisos si se purgan.
        assertThat(tiene("portal.cliente", "DELETE")).isFalse();
        assertThat(tiene("portal.expediente", "DELETE")).isFalse();
        assertThat(tiene("portal.delegacion", "DELETE")).isFalse();
        assertThat(tiene("portal.asignacion_historial", "UPDATE")).isFalse();
        assertThat(tiene("portal.asignacion_historial", "DELETE")).isFalse();
        assertThat(tiene("portal.cliente_cambio", "UPDATE")).isFalse();
        assertThat(tiene("portal.cliente_cambio", "DELETE")).isFalse();
        assertThat(tiene("portal.notificacion", "DELETE")).isTrue();
        assertThat(tiene("catalogo.modalidad", "DELETE")).isFalse();
        assertThat(tiene("catalogo.formulario_version", "DELETE")).isFalse();
        assertThat(tiene("catalogo.catalogo_cambio", "UPDATE")).isFalse();
        assertThat(tiene("catalogo.catalogo_cambio", "DELETE")).isFalse();
        assertThat(tiene("catalogo.formulario_campo", "DELETE")).as("solo el proveedor y solo en borradores").isTrue();
        assertThat(columna("select has_function_privilege('tm_app', 'portal.registrar_auditoria(uuid,text,uuid,text,text,uuid,jsonb,inet,uuid)', 'EXECUTE')"))
                .containsExactly("t");
        assertThat(columna("select has_function_privilege('tm_app', 'portal.hash_evento(bytea,uuid,text,uuid,text,text,uuid,jsonb,inet,uuid,timestamptz)', 'EXECUTE')"))
                .containsExactly("f");
        assertThat(columna("select has_function_privilege('tm_app', 'portal.permitir_owner(regclass)', 'EXECUTE')"))
                .containsExactly("f");
        assertThat(columna("select count(*) from pg_class c join pg_roles r on r.oid = c.relowner "
                + "where r.rolname = 'tm_app' and c.relkind in ('r','v','m','S')")).containsExactly("0");
    }

    private static boolean tiene(String tabla, String privilegio) throws SQLException {
        return "t".equals(columna("select has_table_privilege('tm_app', ?, ?)", tabla, privilegio).get(0));
    }

    @Test
    void catalogosSeLeenParaTodosPeroSoloElProveedorEscribe() {
        assertThat(AccesoSql.contar(null, "select count(*) from catalogo.nacionalidad")).isGreaterThanOrEqualTo(40);
        assertThat(AccesoSql.contar(null, "select count(*) from catalogo.plan_licencia")).isEqualTo(3);
        assertThat(AccesoSql.contar(null, "select count(*) from catalogo.entidad_externa")).isEqualTo(3);
        assertThat(AccesoSql.ejecutarComo(bufete, "MIEMBRO", "insert into catalogo.nacionalidad values (900, 'ZZZ', 'Prueba')")
                .sqlState()).as("un integrante no escribe catalogos").isEqualTo("42501");
        assertThat(AccesoSql.ejecutarComo(bufete, "MIEMBRO", "update catalogo.plan_licencia set nombre = 'x'").filas())
                .as("update filtrado por RLS: 0 filas").isZero();
        assertThat(AccesoSql.ejecutarComo(null, "PROVEEDOR", "insert into catalogo.nacionalidad values (901, 'ZZY', 'Prueba proveedor')")
                .fallo()).as("el proveedor si escribe").isFalse();
    }

    @Test
    void semillaDeCatalogosEsHonesta() throws SQLException {
        assertThat(columna("select modo from catalogo.integracion_config order by entidad_codigo"))
                .containsExactly("SIN_CONEXION", "SIN_CONEXION", "SIN_CONEXION");
        assertThat(columna("select secreto_ref from catalogo.integracion_config order by entidad_codigo"))
                .containsExactly("CSS_API_KEY", "RP_API_KEY", "TE_API_KEY");
        assertThat(columna("select count(*) from catalogo.tipo_documento where vigencia_meses is null and a_validar")).containsExactly("12");
        assertThat(columna("select encode(hash_sha256, 'hex') = encode(digest(convert_to(texto, 'UTF8'), 'sha256'), 'hex') "
                + "from catalogo.aviso_privacidad where version = 'v1.0'")).containsExactly("t");
        assertThat(columna("select codigo from catalogo.plan_licencia where politica_vencida = 'SOLO_LECTURA' order by plan_id"))
                .containsExactly("ESENCIAL", "PROFESIONAL", "INSTITUCIONAL");
    }
}
