package pa.tramites.portal.clientes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/**
 * HU-010 (asignar titular), HU-011 (reasignar con motivo), HU-012 (historial). El titular anterior se conserva en el
 * historial, el cambio NO modifica a los responsables de los expedientes (D02/D03) y solo el administrador asigna.
 */
@Tag("HU-010")
@Tag("HU-011")
@Tag("HU-012")
class ReasignarTitularTest extends ApiTestBase {

    @Test
    void adminReasignaConMotivoConservaElAnteriorYNoCambiaResponsables() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Titular");
        UUID cliente = BufetePrueba.cliente(b.api1, "Reasignable", "Cliente");
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);

        Resp r = b.apiAdmin.post("/api/v1/clientes/" + cliente + "/titular",
                Map.of("titularId", b.abg2.id().toString(), "motivo", "Licencia de abogado1", "revision", 1));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(r.json().path("titularId").asText()).isEqualTo(b.abg2.id().toString());
        // La respuesta del administrador es minimizada.
        assertThat(r.body()).doesNotContain("pasaporte").doesNotContain("PRB-");

        // Historial: alta inicial + reasignacion, con actor, titular anterior y motivo.
        Resp hist = b.api2.get("/api/v1/clientes/" + cliente + "/titularidad");
        assertThat(hist.status()).isEqualTo(200);
        JsonNode filas = hist.json();
        assertThat(filas).hasSize(2);
        JsonNode ultima = filas.get(0);
        assertThat(ultima.path("tipo").asText()).isEqualTo("TITULAR");
        assertThat(ultima.path("anteriorId").asText()).isEqualTo(b.abg1.id().toString());
        assertThat(ultima.path("nuevoId").asText()).isEqualTo(b.abg2.id().toString());
        assertThat(ultima.path("actorId").asText()).isEqualTo(b.admin.id().toString());
        assertThat(ultima.path("motivo").asText()).isEqualTo("Licencia de abogado1");
        assertThat(filas.get(1).path("motivo").asText()).isEqualTo("Alta del cliente");

        // El responsable del expediente NO cambia: sigue siendo abogado1, que mantiene su acceso al caso.
        assertThat(Escenario.escalar("select responsable_id from portal.expediente where expediente_id = ?", exp))
                .isEqualTo(b.abg1.id());
        assertThat(b.api1.get("/api/v1/expedientes/" + exp).status()).isEqualTo(200);
        // El nuevo titular ve la ficha completa; el anterior solo conserva el nivel de responsable (ficha minima).
        assertThat(b.api2.get("/api/v1/clientes/" + cliente).json().path("fichaCompleta").asBoolean()).isTrue();
        Resp anterior = b.api1.get("/api/v1/clientes/" + cliente);
        assertThat(anterior.json().path("nivel").asText()).isEqualTo("RESPONSABLE");
        assertThat(anterior.json().path("fichaCompleta").asBoolean(true)).isFalse();
        // Auditoria y aviso al nuevo titular.
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where objeto_id = ? and accion = 'TITULAR_ASIGNADO'",
                cliente)).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.notificacion where usuario_id = ? and tipo = 'ASIGNACION' "
                + "and ref_id = ?", b.abg2.id(), cliente)).isEqualTo(1);
    }

    @Test
    void validacionesDeLaReasignacion() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Titular Valida");
        UUID cliente = BufetePrueba.cliente(b.api1, "Validado", "Cliente");
        String url = "/api/v1/clientes/" + cliente + "/titular";

        // Motivo obligatorio.
        Resp sinMotivo = b.apiAdmin.post(url, Map.of("titularId", b.abg2.id().toString(), "motivo", " "));
        assertThat(sinMotivo.status()).isEqualTo(422);
        // Mismo titular.
        assertThat(b.apiAdmin.post(url, Map.of("titularId", b.abg1.id().toString(), "motivo", "x")).codigo()).isEqualTo("SIN_CAMBIO");
        // A un asistente o un auditor: no son abogados.
        assertThat(b.apiAdmin.post(url, Map.of("titularId", b.asistente.id().toString(), "motivo", "x")).codigo())
                .isEqualTo("TITULAR_INVALIDO");
        assertThat(b.apiAdmin.post(url, Map.of("titularId", b.auditor.id().toString(), "motivo", "x")).codigo())
                .isEqualTo("TITULAR_INVALIDO");
        // A un abogado sin idoneidad vigente.
        UUID sinIdoneidad = escenario().crearMiembro(b.id, "sinid", Rol.ABOGADO).id();
        assertThat(b.apiAdmin.post(url, Map.of("titularId", sinIdoneidad.toString(), "motivo", "x")).codigo())
                .isEqualTo("TITULAR_SIN_IDONEIDAD");
        // A alguien de otro bufete: no es un miembro de este bufete.
        BufetePrueba otro = new BufetePrueba(this, escenario(), "Bufete Titular Otro");
        Resp ajeno = b.apiAdmin.post(url, Map.of("titularId", otro.abg1.id().toString(), "motivo", "x"));
        assertThat(ajeno.status()).isEqualTo(422);
        // Revision obsoleta.
        assertThat(b.apiAdmin.post(url, Map.of("titularId", b.abg2.id().toString(), "motivo", "x", "revision", 9)).status())
                .isEqualTo(409);
        // Nadie mas puede asignar: el titular, otro abogado, el asistente y el auditor reciben 403; el revisor tambien.
        Map<String, Object> pedido = Map.of("titularId", b.abg2.id().toString(), "motivo", "Me conviene");
        assertThat(b.api1.post(url, pedido).status()).isEqualTo(403);
        assertThat(b.api2.post(url, pedido).status()).isEqualTo(403);
        assertThat(b.apiAsistente.post(url, pedido).status()).isEqualTo(403);
        assertThat(b.apiAuditor.post(url, pedido).status()).isEqualTo(403);
        assertThat(b.apiRevisor.post(url, pedido).status()).isEqualTo(403);
        // Cliente de otro bufete: 404 uniforme para el administrador.
        assertThat(otro.apiAdmin.post(url, pedido).status()).isEqualTo(404);
        assertThat(Escenario.escalar("select abogado_titular_id from portal.cliente where cliente_id = ?", cliente))
                .isEqualTo(b.abg1.id());
    }

    @Test
    void laBdExigeMotivoYElHistorialEsDeSoloAnexado() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Titular Bd");
        UUID cliente = BufetePrueba.cliente(b.api1, "Bd", "Cliente");
        // UPDATE directo del titular SIN motivo: el trigger lo rechaza (traza obligatoria).
        var sinMotivo = pa.tramites.portal.testsupport.AccesoSql.ejecutar(b.id,
                "UPDATE portal.cliente SET abogado_titular_id = ? WHERE cliente_id = ?", b.abg2.id(), cliente);
        assertThat(sinMotivo.fallo()).isTrue();
        assertThat(sinMotivo.mensaje()).contains("ASIGNACION_SIN_MOTIVO");
        // El historial no admite UPDATE ni DELETE ni siquiera para tm_app con privilegios (append-only).
        assertThat(pa.tramites.portal.testsupport.AccesoSql.ejecutar(b.id,
                "UPDATE portal.asignacion_historial SET motivo = 'x' WHERE cliente_id = ?", cliente).fallo()).isTrue();
        assertThat(pa.tramites.portal.testsupport.AccesoSql.ejecutar(b.id,
                "DELETE FROM portal.asignacion_historial WHERE cliente_id = ?", cliente).fallo()).isTrue();
        assertThat(Escenario.contar("select count(*) from portal.asignacion_historial where cliente_id = ?", cliente)).isEqualTo(1);
    }
}
