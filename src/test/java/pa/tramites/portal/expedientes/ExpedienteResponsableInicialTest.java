package pa.tramites.portal.expedientes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/**
 * HU-018 (crear expediente), HU-019 (responsable inicial = titular), HU-009 (casos del cliente) y HU-056 (version de
 * formulario fijada). Se abre solo desde la ficha del titular; las ampliaciones no se pueden crear.
 */
@Tag("HU-018")
@Tag("HU-019")
@Tag("HU-009")
class ExpedienteResponsableInicialTest extends ApiTestBase {

    @Test
    void elTitularAbreElCasoSiendoSuResponsableConCodigoSecuencialYFormularioFijado() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Expediente");
        UUID cliente = BufetePrueba.cliente(b.api1, "Con", "Expediente");

        Resp r = b.api1.post("/api/v1/expedientes", Map.of("clienteId", cliente.toString(), "modalidadId", BufetePrueba.MATRIMONIO));
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        JsonNode e = r.json();
        assertThat(e.path("codigo").asText()).matches("EXP-\\d{4}-\\d{6}");
        assertThat(e.path("codigo").asText()).startsWith("EXP-" + BufetePrueba.hoy().getYear() + "-");
        assertThat(e.path("responsable").path("id").asText()).isEqualTo(b.abg1.id().toString());
        assertThat(e.path("fase").asText()).isEqualTo("BORRADOR");
        assertThat(e.path("seguimiento").asText()).isEqualTo("NO_PRESENTADO");
        assertThat(e.path("esResidencia").asBoolean()).isTrue();
        assertThat(e.path("esDemostracion").asBoolean()).isTrue();
        assertThat(e.path("versionActual").path("estado").asText()).isEqualTo("BORRADOR");
        assertThat(e.path("versionActual").path("numero").asInt()).isEqualTo(1);
        assertThat(e.path("versionActual").path("datosRevision").asInt()).isEqualTo(1);
        // La version del formulario vigente quedo fijada, con fuente y marca "A validar".
        assertThat(e.path("formulario").path("estado").asText()).isEqualTo("PUBLICADA");
        assertThat(e.path("formulario").path("aValidar").asBoolean()).isTrue();
        assertThat(e.path("formulario").path("fuente").asText()).isNotBlank();
        // Requisitos del catalogo: 3 documentos + 2 verificaciones del piloto de matrimonio.
        assertThat(e.path("requisitos")).hasSize(5);
        assertThat(e.path("requisitos").get(0).path("estado").asText()).isEqualTo("SIN_EVIDENCIA");
        assertThat(e.path("acciones").path("asignarRevisor").asBoolean()).isTrue();

        // Codigos consecutivos por bufete y anio.
        JsonNode e2 = BufetePrueba.expediente(b.api1, cliente, BufetePrueba.PENSIONADO);
        int n1 = Integer.parseInt(e.path("codigo").asText().substring(9));
        int n2 = Integer.parseInt(e2.path("codigo").asText().substring(9));
        assertThat(n2).isEqualTo(n1 + 1);
        UUID id = UUID.fromString(e.path("id").asText());
        // Traza del responsable inicial y del hito de apertura; auditoria.
        assertThat(Escenario.contar("select count(*) from portal.asignacion_historial where expediente_id = ? "
                + "and tipo = 'RESPONSABLE' and anterior_id is null and nuevo_id = ?", id, b.abg1.id())).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.expediente_hito where expediente_id = ? and tipo = 'APERTURA'", id))
                .isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where objeto_id = ? "
                + "and accion = 'EXPEDIENTE_CREADO'", id)).isEqualTo(1);
        // HU-009: el cliente lista sus casos con responsable, fase y seguimiento.
        Resp casos = b.api1.get("/api/v1/clientes/" + cliente + "/expedientes");
        assertThat(casos.json().path("total").asInt()).isEqualTo(2);
        assertThat(casos.json().path("items").get(0).path("responsable").path("nombre").asText()).isNotBlank();
        assertThat(casos.json().path("items").get(0).path("fase").asText()).isEqualTo("BORRADOR");
    }

    @Test
    void soloElTitularAbreElCasoYSoloEnModalidadesCreables() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Expediente Reglas");
        UUID cliente = BufetePrueba.cliente(b.api1, "Reglas", "Apertura");
        Map<String, Object> cuerpo = Map.of("clienteId", cliente.toString(), "modalidadId", BufetePrueba.MATRIMONIO);

        assertThat(b.api2.post("/api/v1/expedientes", cuerpo).status()).as("otro abogado: cliente ajeno").isEqualTo(404);
        assertThat(b.apiAdmin.post("/api/v1/expedientes", cuerpo).status()).as("administrador").isEqualTo(403);
        assertThat(b.apiAsistente.post("/api/v1/expedientes", cuerpo).status()).as("asistente").isEqualTo(403);
        assertThat(b.apiRevisor.post("/api/v1/expedientes", cuerpo).status()).as("revisor sin relacion").isEqualTo(404);
        assertThat(b.apiAuditor.post("/api/v1/expedientes", cuerpo).status()).isEqualTo(403);

        // Delegar el cliente al asistente tampoco le permite abrir casos (solo el titular, matriz fila 20).
        b.api1.post("/api/v1/clientes/" + cliente + "/delegaciones", Map.of("asistenteId", b.asistente.id().toString()));
        assertThat(b.apiAsistente.post("/api/v1/expedientes", cuerpo).status()).isEqualTo(403);

        // Ampliaciones: visibles pero no creables. Modalidad inexistente: 422.
        Resp ampliacion = b.api1.post("/api/v1/expedientes",
                Map.of("clienteId", cliente.toString(), "modalidadId", BufetePrueba.DEPENDIENTE));
        assertThat(ampliacion.status()).isEqualTo(409);
        assertThat(ampliacion.codigo()).isEqualTo("MODALIDAD_NO_CREABLE");
        assertThat(b.api1.post("/api/v1/expedientes", Map.of("clienteId", cliente.toString(), "modalidadId", 99)).codigo())
                .isEqualTo("MODALIDAD_INVALIDA");
        assertThat(b.api1.post("/api/v1/expedientes", Map.of("clienteId", UUID.randomUUID().toString(), "modalidadId", 1)).status())
                .isEqualTo(404);
        assertThat(Escenario.contar("select count(*) from portal.expediente where bufete_id = ?", b.id)).isZero();
    }

    @Test
    void elExpedienteNoExisteEnLaBdSinResponsableNiConClienteOResponsableDeOtroBufete() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Expediente Bd");
        BufetePrueba otro = new BufetePrueba(this, escenario(), "Bufete Expediente Bd Otro");
        UUID cliente = BufetePrueba.cliente(b.api1, "Bd", "Cliente");
        UUID formulario = (UUID) Escenario.escalar("select formulario_version_id from catalogo.formulario_version "
                + "where modalidad_id = 1 and estado = 'PUBLICADA'");
        // FK compuesta: responsable de OTRO bufete -> violacion de clave foranea (caso de seguridad 3).
        var r = pa.tramites.portal.testsupport.AccesoSql.ejecutar(b.id, """
                INSERT INTO portal.expediente (bufete_id, cliente_id, codigo, modalidad_id, formulario_version_id, responsable_id)
                VALUES (?, ?, 'EXP-9999-000001', 1, ?, ?)""", b.id, cliente, formulario, otro.abg1.id());
        assertThat(r.fallo()).isTrue();
        assertThat(r.sqlState()).isEqualTo("23503");
        // Cliente de otro bufete: tambien FK.
        UUID clienteAjeno = BufetePrueba.cliente(otro.api1, "Ajeno", "Cliente");
        var r2 = pa.tramites.portal.testsupport.AccesoSql.ejecutar(b.id, """
                INSERT INTO portal.expediente (bufete_id, cliente_id, codigo, modalidad_id, formulario_version_id, responsable_id)
                VALUES (?, ?, 'EXP-9999-000002', 1, ?, ?)""", b.id, clienteAjeno, formulario, b.abg1.id());
        assertThat(r2.sqlState()).isEqualTo("23503");
        // Responsable que es asistente: el trigger lo rechaza (D02).
        var r3 = pa.tramites.portal.testsupport.AccesoSql.ejecutar(b.id, """
                INSERT INTO portal.expediente (bufete_id, cliente_id, codigo, modalidad_id, formulario_version_id, responsable_id)
                VALUES (?, ?, 'EXP-9999-000003', 1, ?, ?)""", b.id, cliente, formulario, b.asistente.id());
        assertThat(r3.fallo()).isTrue();
        assertThat(r3.mensaje()).contains("RESPONSABLE_INVALIDO");
    }
}
