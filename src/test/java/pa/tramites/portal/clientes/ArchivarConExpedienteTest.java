package pa.tramites.portal.clientes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/** HU-013 (archivar sin borrar, rechaza con expediente abierto) y HU-014 (reactivar sin duplicar). */
@Tag("HU-013")
@Tag("HU-014")
class ArchivarConExpedienteTest extends ApiTestBase {

    @Test
    void archivaSinBorrarYReactivaElMismoRegistroSinDuplicar() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Archivo");
        UUID id = BufetePrueba.cliente(b.api1, "Archivable", "Cliente");

        Resp a = b.api1.post("/api/v1/clientes/" + id + "/archivar", null);
        assertThat(a.status()).as(a.body()).isEqualTo(200);
        assertThat(a.json().path("estado").asText()).isEqualTo("ARCHIVADO");
        assertThat(a.json().path("archivadoEn").asText()).isNotBlank();
        // No se borra: el registro existe y no aparece en la cartera por defecto, pero si con estado=ARCHIVADO/TODOS.
        assertThat(Escenario.contar("select count(*) from portal.cliente where cliente_id = ?", id)).isEqualTo(1);
        assertThat(b.api1.get("/api/v1/clientes").json().path("total").asInt()).isZero();
        assertThat(b.api1.get("/api/v1/clientes?estado=ARCHIVADO").json().path("total").asInt()).isEqualTo(1);
        assertThat(b.api1.get("/api/v1/clientes?estado=TODOS").json().path("total").asInt()).isEqualTo(1);
        // Archivar de nuevo es idempotente. Un cliente archivado no se edita ni se abre un expediente.
        assertThat(b.api1.post("/api/v1/clientes/" + id + "/archivar", null).status()).isEqualTo(200);
        Map<String, Object> cambio = BufetePrueba.clienteJson("Nuevo", "Nombre", 2);
        cambio.put("revision", a.json().path("revision").asInt());
        assertThat(b.api1.put("/api/v1/clientes/" + id, cambio).codigo()).isEqualTo("CLIENTE_ARCHIVADO");
        Resp exp = b.api1.post("/api/v1/expedientes", Map.of("clienteId", id.toString(), "modalidadId", 1));
        assertThat(exp.status()).isEqualTo(409);
        assertThat(exp.codigo()).isEqualTo("CLIENTE_ARCHIVADO");

        Resp r = b.api1.post("/api/v1/clientes/" + id + "/reactivar", null);
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(r.json().path("estado").asText()).isEqualTo("ACTIVO");
        assertThat(r.json().has("archivadoEn")).isFalse();
        assertThat(r.json().path("clienteId").asText()).isEqualTo(id.toString());
        assertThat(Escenario.contar("select count(*) from portal.cliente where bufete_id = ?", b.id)).isEqualTo(1);
        assertThat(b.api1.get("/api/v1/clientes").json().path("total").asInt()).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where objeto_id = ? "
                + "and accion in ('CLIENTE_ARCHIVADO','CLIENTE_REACTIVADO')", id)).isEqualTo(2);
    }

    @Test
    void conUnExpedienteAbiertoNoSePuedeArchivarYConTodosCerradosSi() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Archivo Exp");
        UUID id = BufetePrueba.cliente(b.api1, "ConCaso", "Abierto");
        UUID exp = BufetePrueba.expedienteId(b.api1, id, BufetePrueba.EDUCACION);

        Resp rechazo = b.api1.post("/api/v1/clientes/" + id + "/archivar", null);
        assertThat(rechazo.status()).isEqualTo(409);
        assertThat(rechazo.codigo()).isEqualTo("CLIENTE_CON_EXPEDIENTES_ABIERTOS");
        assertThat(rechazo.json().path("expedientesAbiertos").asInt()).isEqualTo(1);
        assertThat(Escenario.escalar("select estado from portal.cliente where cliente_id = ?", id)).isEqualTo("ACTIVO");

        // Cerrar el caso (el flujo de cierre llega en F8): ahora si se archiva.
        Escenario.ejecutar("UPDATE portal.expediente SET fase = 'LISTO_PARA_PRESENTAR', seguimiento = 'CERRADO', "
                + "cerrado_en = now() WHERE expediente_id = ?", exp);
        assertThat(b.api1.post("/api/v1/clientes/" + id + "/archivar", null).status()).isEqualTo(200);
    }

    @Test
    void soloElTitularArchivaYReactiva() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Archivo Perm");
        UUID id = BufetePrueba.cliente(b.api1, "Protegido", "Cliente");
        assertThat(b.api2.post("/api/v1/clientes/" + id + "/archivar", null).status()).isEqualTo(404);
        assertThat(b.apiAdmin.post("/api/v1/clientes/" + id + "/archivar", null).status()).isEqualTo(403);
        assertThat(b.apiAsistente.post("/api/v1/clientes/" + id + "/archivar", null).status()).as("asistente sin delegacion").isEqualTo(404);
        assertThat(b.api1.post("/api/v1/clientes/" + id + "/archivar", Map.of("revision", 99)).status()).isEqualTo(409);
        assertThat(Escenario.escalar("select estado from portal.cliente where cliente_id = ?", id)).isEqualTo("ACTIVO");
    }
}
