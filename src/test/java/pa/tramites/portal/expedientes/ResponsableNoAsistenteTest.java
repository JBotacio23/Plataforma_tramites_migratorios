package pa.tramites.portal.expedientes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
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

/**
 * HU-020 (cambiar responsable) y D02: solo el administrador reasigna, nunca a un asistente; con motivo, historial y
 * revision; la reasignacion no cambia al titular del cliente ni concede poder (D03).
 */
@Tag("HU-020")
class ResponsableNoAsistenteTest extends ApiTestBase {

    @Test
    void adminReasignaAunAbogadoActivoConMotivoHistorialYAviso() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Responsable");
        UUID cliente = BufetePrueba.cliente(b.api1, "Reasignado", "Caso");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);

        Resp r = b.apiAdmin.post("/api/v1/expedientes/" + exp + "/responsable",
                Map.of("responsableId", b.abg2.id().toString(), "motivo", "Carga de trabajo", "revision", 1));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(r.json().path("responsable").path("id").asText()).isEqualTo(b.abg2.id().toString());
        assertThat(r.json().path("revision").asInt()).isEqualTo(2);
        // La respuesta del administrador es minimizada: sin datos de contacto ni pasaporte.
        assertThat(r.body()).doesNotContain("PRB-").doesNotContain("pasaporte");

        // Historial con ambos responsables y el motivo.
        JsonNode hist = b.api2.get("/api/v1/expedientes/" + exp + "/asignaciones").json();
        assertThat(hist).hasSize(2);
        assertThat(hist.get(0).path("tipo").asText()).isEqualTo("RESPONSABLE");
        assertThat(hist.get(0).path("anteriorId").asText()).isEqualTo(b.abg1.id().toString());
        assertThat(hist.get(0).path("nuevoId").asText()).isEqualTo(b.abg2.id().toString());
        assertThat(hist.get(0).path("motivo").asText()).isEqualTo("Carga de trabajo");
        assertThat(hist.get(0).path("actorId").asText()).isEqualTo(b.admin.id().toString());

        // El titular del cliente NO cambia (D02/D03) y sigue viendo el caso; el nuevo responsable lo ve y actua sobre el.
        assertThat(Escenario.escalar("select abogado_titular_id from portal.cliente where cliente_id = ?", cliente))
                .isEqualTo(b.abg1.id());
        assertThat(b.api1.get("/api/v1/expedientes/" + exp).status()).isEqualTo(200);
        JsonNode detalle = b.api2.get("/api/v1/expedientes/" + exp).json();
        assertThat(detalle.path("nivel").asText()).isEqualTo("RESPONSABLE");
        assertThat(detalle.path("acciones").path("registrarVencimiento").asBoolean()).isTrue();
        // El responsable anterior (que es titular) ya no puede registrar vencimiento sobre el caso.
        assertThat(b.api1.post("/api/v1/expedientes/" + exp + "/vencimiento",
                Map.of("venceEn", BufetePrueba.hoy().plusDays(5).toString(), "motivo", "x", "revision", 2)).status())
                .isEqualTo(403);
        assertThat(Escenario.contar("select count(*) from portal.notificacion where usuario_id = ? and ref_id = ? "
                + "and tipo = 'ASIGNACION'", b.abg2.id(), exp)).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where objeto_id = ? "
                + "and accion = 'RESPONSABLE_REASIGNADO'", exp)).isEqualTo(1);
    }

    @Test
    void nuncaSeAsignaAUnAsistenteOAUnNoAbogadoYSoloElAdministradorLoHace() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Responsable Reglas");
        UUID cliente = BufetePrueba.cliente(b.api1, "Reglas", "Responsable");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.EDUCACION);
        String url = "/api/v1/expedientes/" + exp + "/responsable";

        for (UUID invalido : new UUID[] {b.asistente.id(), b.auditor.id(), b.admin.id(), UUID.randomUUID()}) {
            Resp r = b.apiAdmin.post(url, Map.of("responsableId", invalido.toString(), "motivo", "x", "revision", 1));
            assertThat(r.status()).isEqualTo(422);
            assertThat(r.codigo()).isEqualTo("RESPONSABLE_NO_ABOGADO");
        }
        // Un abogado desactivado tampoco.
        UUID inactivo = escenario().crearMiembro(b.id, "inact", Rol.ABOGADO).id();
        BufetePrueba.darIdoneidad(inactivo);
        Escenario.ejecutar("UPDATE portal.miembro SET activo = false WHERE usuario_id = ?", inactivo);
        assertThat(b.apiAdmin.post(url, Map.of("responsableId", inactivo.toString(), "motivo", "x", "revision", 1)).codigo())
                .isEqualTo("RESPONSABLE_NO_ABOGADO");
        // Motivo obligatorio, mismo responsable, revision obsoleta.
        assertThat(b.apiAdmin.post(url, Map.of("responsableId", b.abg2.id().toString(), "motivo", " ", "revision", 1)).status())
                .isEqualTo(422);
        assertThat(b.apiAdmin.post(url, Map.of("responsableId", b.abg1.id().toString(), "motivo", "x", "revision", 1)).codigo())
                .isEqualTo("SIN_CAMBIO");
        assertThat(b.apiAdmin.post(url, Map.of("responsableId", b.abg2.id().toString(), "motivo", "x", "revision", 7)).status())
                .isEqualTo(409);
        // Ni el titular, ni otro abogado, ni el asistente, ni el revisor reasignan.
        Map<String, Object> pedido = Map.of("responsableId", b.abg2.id().toString(), "motivo", "x", "revision", 1);
        assertThat(b.api1.post(url, pedido).status()).isEqualTo(403);
        assertThat(b.api2.post(url, pedido).status()).isEqualTo(403);
        assertThat(b.apiAsistente.post(url, pedido).status()).isEqualTo(403);
        assertThat(b.apiRevisor.post(url, pedido).status()).isEqualTo(403);
        assertThat(Escenario.escalar("select responsable_id from portal.expediente where expediente_id = ?", exp))
                .isEqualTo(b.abg1.id());

        // Expediente de otro bufete: 404 uniforme para el administrador.
        BufetePrueba otro = new BufetePrueba(this, escenario(), "Bufete Responsable Otro");
        assertThat(otro.apiAdmin.post(url, pedido).status()).isEqualTo(404);
    }

    @Test
    void laBdRechazaUnResponsableAsistenteYElCambioSinMotivo() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Responsable Bd");
        UUID cliente = BufetePrueba.cliente(b.api1, "Bd", "Responsable");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.EDUCACION);
        var asistente = AccesoSql.ejecutar(b.id, "UPDATE portal.expediente SET responsable_id = ? WHERE expediente_id = ?",
                b.asistente.id(), exp);
        assertThat(asistente.fallo()).isTrue();
        assertThat(asistente.mensaje()).contains("RESPONSABLE_INVALIDO");
        var sinMotivo = AccesoSql.ejecutar(b.id, "UPDATE portal.expediente SET responsable_id = ? WHERE expediente_id = ?",
                b.abg2.id(), exp);
        assertThat(sinMotivo.fallo()).isTrue();
        assertThat(sinMotivo.mensaje()).contains("ASIGNACION_SIN_MOTIVO");
    }
}
