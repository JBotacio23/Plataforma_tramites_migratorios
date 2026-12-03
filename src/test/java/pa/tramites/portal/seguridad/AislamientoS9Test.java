package pa.tramites.portal.seguridad;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/**
 * S9: las 6 tablas nuevas (V19/V20) quedan aisladas por bufete con RLS para el rol de la aplicacion y sin DELETE:
 * lo que registra un bufete no lo ve otro, ni sin contexto, ni por la API.
 */
@Tag("HU-114")
@Tag("HU-125")
@Tag("HU-126")
@Tag("HU-128")
@Tag("HU-137")
@Tag("HU-143")
class AislamientoS9Test extends ApiTestBase {

    private static final List<String> TABLAS = List.of("linea_base", "exportacion_log", "retencion_politica",
            "retencion_ejecucion", "solicitud_derechos", "incidente_seguridad");

    @Test
    void lasTablasDeS9NoSeFiltranEntreBufetesNiSinContexto() {
        BufetePrueba a = new BufetePrueba(this, escenario(), "Bufete S9 RLS A");
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete S9 RLS B");
        // Una fila en cada tabla nueva, todo por la API del bufete A.
        assertThat(a.apiAdmin.post("/api/v1/reportes/linea-base", Map.of("desde", "2026-01-01", "hasta", "2026-01-31",
                "muestra", 0, "metodo", "Sin medición previa registrada")).status()).isEqualTo(201);
        assertThat(a.apiAdmin.get("/api/v1/reportes/exportar?tipo=SUBSANACIONES&formato=JSON").status()).isEqualTo(200);
        assertThat(a.apiAdmin.put("/api/v1/privacidad/retencion", Map.of("politicas", List.of(Map.of("tipoDato",
                "SESION", "accion", "BORRAR", "plazoMeses", 1)))).status()).isEqualTo(200);
        assertThat(a.apiAdmin.post("/api/v1/privacidad/retencion/ejecutar", Map.of()).status()).isEqualTo(200);
        assertThat(a.apiAdmin.post("/api/v1/privacidad/solicitudes", Map.of("tipo", "ACCESO", "solicitante",
                "Titular de los datos", "legitimacion", "Documento de identidad presentado")).status()).isEqualTo(201);
        assertThat(a.apiAdmin.post("/api/v1/seguridad/incidentes", Map.of("titulo", "Equipo extraviado",
                "descripcion", "Se extravió un portátil cifrado del área de archivo", "impacto", "BAJO",
                "detectadoEn", OffsetDateTime.now(ZoneOffset.UTC).minusHours(1).toString())).status()).isEqualTo(201);

        for (String t : TABLAS) {
            String sql = "select count(*) from portal." + t;
            assertThat(AccesoSql.contar(a.id, sql)).as(t + " visible para su bufete").isPositive();
            assertThat(AccesoSql.contar(b.id, sql)).as(t + " oculta para otro bufete").isZero();
            assertThat(AccesoSql.contar(null, sql)).as(t + " oculta sin contexto").isZero();
            assertThat(Escenario.contar("select count(*) from information_schema.role_table_grants where table_schema = "
                    + "'portal' and table_name = ? and privilege_type in ('DELETE', 'TRUNCATE') and grantee not in "
                    + "(select tableowner from pg_tables where schemaname = 'portal' and tablename = ?)", t, t))
                    .as(t + " sin DELETE ni TRUNCATE para la aplicacion").isZero();
        }
        // Por la API, el bufete B no ve nada de A.
        assertThat(b.apiAdmin.get("/api/v1/privacidad/solicitudes").json()).isEmpty();
        assertThat(b.apiAdmin.get("/api/v1/seguridad/incidentes").json()).isEmpty();
        assertThat(b.apiAdmin.get("/api/v1/reportes/linea-base").json()).isEmpty();
    }
}
