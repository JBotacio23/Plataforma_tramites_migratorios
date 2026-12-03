package pa.tramites.portal.expedientes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/** HU-021 / D05 (parcial): el revisor asignado debe ser independiente: ni el responsable ni quien preparo el caso. */
@Tag("HU-021")
class RevisorIndependienteTest extends ApiTestBase {

    @Test
    void elResponsableAsignaUnRevisorIndependienteYQuedaEnElHistorial() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Revisor");
        UUID cliente = BufetePrueba.cliente(b.api1, "Con", "Revisor");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.SOLVENCIA);

        Resp r = b.api1.post("/api/v1/expedientes/" + exp + "/revisor",
                Map.of("revisorId", b.revisor.id().toString(), "revision", 1));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(r.json().path("revisor").path("id").asText()).isEqualTo(b.revisor.id().toString());
        assertThat(r.json().path("revision").asInt()).isEqualTo(2);
        assertThat(Escenario.contar("select count(*) from portal.asignacion_historial where expediente_id = ? "
                + "and tipo = 'REVISOR' and nuevo_id = ?", exp, b.revisor.id())).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.notificacion where usuario_id = ? and ref_id = ?",
                b.revisor.id(), exp)).isEqualTo(1);
        // Mientras el caso esta en borrador, el revisor aun no lo ve (solo casos ya remitidos): 404 uniforme.
        assertThat(b.apiRevisor.get("/api/v1/expedientes/" + exp).status()).isEqualTo(404);
        // Remitido a revision: el revisor lo ve y su cliente aparece como ficha minima.
        Escenario.ejecutar("UPDATE portal.expediente SET fase = 'EN_REVISION_INTERNA' WHERE expediente_id = ?", exp);
        Resp visto = b.apiRevisor.get("/api/v1/expedientes/" + exp);
        assertThat(visto.status()).isEqualTo(200);
        assertThat(visto.json().path("nivel").asText()).isEqualTo("REVISOR");
        Resp ficha = b.apiRevisor.get("/api/v1/clientes/" + cliente);
        assertThat(ficha.json().path("fichaCompleta").asBoolean(true)).isFalse();
        assertThat(b.apiRevisor.get("/api/v1/notificaciones/contadores").json().path("enRevision").asInt()).isEqualTo(1);
    }

    @Test
    void independenciaImpuestaPorServicioYPorBaseDeDatos() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Revisor Indep");
        UUID cliente = BufetePrueba.cliente(b.api1, "Indep", "Revisor");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.SOLVENCIA);
        String url = "/api/v1/expedientes/" + exp + "/revisor";

        // Rol incorrecto: asistente, auditor, administrador o un abogado sin rol REVISOR -> 422 REVISOR_INVALIDO.
        for (UUID invalido : new UUID[] {b.asistente.id(), b.auditor.id(), b.admin.id(), b.abg2.id(), UUID.randomUUID()}) {
            Resp r = b.api1.post(url, Map.of("revisorId", invalido.toString(), "revision", 1));
            assertThat(r.status()).isEqualTo(422);
            assertThat(r.codigo()).isEqualTo("REVISOR_INVALIDO");
        }
        // Un preparador del caso (editor de alguna version) no puede ser su revisor.
        UUID version = (UUID) Escenario.escalar("select version_actual_id from portal.expediente where expediente_id = ?", exp);
        Escenario.ejecutar("INSERT INTO portal.expediente_version_preparador (bufete_id, version_id, usuario_id) VALUES (?, ?, ?)",
                b.id, version, b.revisor.id());
        Resp prep = b.api1.post(url, Map.of("revisorId", b.revisor.id().toString(), "revision", 1));
        assertThat(prep.status()).isEqualTo(422);
        assertThat(prep.codigo()).isEqualTo("REVISOR_NO_INDEPENDIENTE");
        // Otro revisor independiente si se acepta.
        UUID otroRevisor = escenario().crearMiembro(b.id, "rev2", Rol.ABOGADO, Rol.REVISOR).id();
        assertThat(b.api1.post(url, Map.of("revisorId", otroRevisor.toString(), "revision", 1)).status()).isEqualTo(200);

        // Solo el responsable asigna: ni otro abogado (404, no ve el caso), ni el administrador, ni el asistente.
        assertThat(b.api2.post(url, Map.of("revisorId", otroRevisor.toString(), "revision", 2)).status()).isEqualTo(404);
        assertThat(b.apiAdmin.post(url, Map.of("revisorId", otroRevisor.toString(), "revision", 2)).status()).isEqualTo(403);
        assertThat(b.apiAsistente.post(url, Map.of("revisorId", otroRevisor.toString(), "revision", 2)).status()).isEqualTo(403);
        // Revision obsoleta.
        assertThat(b.api1.post(url, Map.of("revisorId", b.revisor.id().toString(), "revision", 1)).status())
                .isIn(409, 422);

        // BD (defensa en profundidad): revisor = responsable viola el CHECK; un preparador viola el trigger.
        var igual = AccesoSql.ejecutar(b.id, "UPDATE portal.expediente SET revisor_id = responsable_id WHERE expediente_id = ?", exp);
        assertThat(igual.fallo()).isTrue();
        var preparador = AccesoSql.ejecutar(b.id, "UPDATE portal.expediente SET revisor_id = ? WHERE expediente_id = ?",
                b.revisor.id(), exp);
        assertThat(preparador.fallo()).isTrue();
        assertThat(preparador.mensaje()).contains("REVISOR_NO_INDEPENDIENTE");
        var noRevisor = AccesoSql.ejecutar(b.id, "UPDATE portal.expediente SET revisor_id = ? WHERE expediente_id = ?",
                b.abg2.id(), exp);
        assertThat(noRevisor.mensaje()).contains("REVISOR_INVALIDO");
    }
}
