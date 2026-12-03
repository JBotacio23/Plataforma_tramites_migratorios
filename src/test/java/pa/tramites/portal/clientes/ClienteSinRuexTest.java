package pa.tramites.portal.clientes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/** HU-001 (registrar cliente sin RUEX) y D01: titular obligatorio, identificador interno distinto del RUEX, sin cuenta. */
@Tag("HU-001")
@Tag("HU-007")
class ClienteSinRuexTest extends ApiTestBase {

    @Test
    void abogadoRegistraClienteSinRuexSiendoSuTitularYSinCrearCuenta() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Alta");
        long cuentasAntes = Escenario.contar("select count(*) from portal.miembro where bufete_id = ?", b.id);

        Map<String, Object> cuerpo = BufetePrueba.clienteJson("Camila", "Restrepo", 2);
        Resp r = b.api1.post("/api/v1/clientes", cuerpo);

        assertThat(r.status()).as(r.body()).isEqualTo(201);
        JsonNode c = r.json();
        assertThat(c.path("clienteId").asText()).matches("[0-9a-f-]{36}");
        assertThat(c.has("ruex")).as("el RUEX es opcional y nunca se inventa").isFalse();
        assertThat(c.path("titularId").asText()).isEqualTo(b.abg1.id().toString());
        assertThat(c.path("estado").asText()).isEqualTo("ACTIVO");
        assertThat(c.path("nivel").asText()).isEqualTo("TITULAR");
        assertThat(c.path("fichaCompleta").asBoolean()).isTrue();
        assertThat(c.path("revision").asInt()).isEqualTo(1);
        assertThat(c.path("pasaporte").asText()).isEqualTo(cuerpo.get("pasaporte"));
        // D01: sin cuenta de usuario para el migrante (no existe cliente.usuario_id).
        assertThat(Escenario.contar("select count(*) from portal.miembro where bufete_id = ?", b.id)).isEqualTo(cuentasAntes);
        assertThat(Escenario.contar("select count(*) from information_schema.columns "
                + "where table_schema = 'portal' and table_name = 'cliente' and column_name = 'usuario_id'")).isZero();
        // El titular inicial queda en el historial de titularidad.
        assertThat(Escenario.contar("select count(*) from portal.asignacion_historial where cliente_id = ? and tipo = 'TITULAR' "
                + "and anterior_id is null and nuevo_id = ?", UUID.fromString(c.path("clienteId").asText()), b.abg1.id()))
                .isEqualTo(1);
    }

    @Test
    void laAuditoriaRegistraElAltaSinPasaporteNiRuex() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Alta Audit");
        Map<String, Object> cuerpo = BufetePrueba.clienteJson("Mateo", "Fernandez", 17);
        cuerpo.put("ruex", "E-8-123456");
        Resp r = b.api1.post("/api/v1/clientes", cuerpo);
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        UUID id = UUID.fromString(r.json().path("clienteId").asText());
        String detalle = (String) Escenario.escalar("select detalle::text from portal.auditoria_evento "
                + "where objeto_id = ? and accion = 'CLIENTE_CREADO'", id);
        assertThat(detalle).isNotNull().doesNotContain(cuerpo.get("pasaporte").toString()).doesNotContain("E-8-123456");
        assertThat(r.json().path("ruex").asText()).isEqualTo("E-8-123456");
    }

    @Test
    void validacionesDeAltaYTitularObligatorio() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Alta Valida");
        Map<String, Object> sinNombre = BufetePrueba.clienteJson("", "X", 2);
        assertThat(b.api1.post("/api/v1/clientes", sinNombre).status()).isEqualTo(422);
        Map<String, Object> nacionalidadFalsa = BufetePrueba.clienteJson("Ana", "Lopez", 999);
        Resp r = b.api1.post("/api/v1/clientes", nacionalidadFalsa);
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body()).contains("nacionalidadId");
        Map<String, Object> pasaporteCorto = BufetePrueba.clienteJson("Ana", "Lopez", 2);
        pasaporteCorto.put("pasaporte", "A-1");
        assertThat(b.api1.post("/api/v1/clientes", pasaporteCorto).status()).isEqualTo(422);
        Map<String, Object> futuro = BufetePrueba.clienteJson("Ana", "Lopez", 2);
        futuro.put("fechaNacimiento", "2999-01-01");
        assertThat(b.api1.post("/api/v1/clientes", futuro).status()).isEqualTo(422);

        // El asistente no puede ser titular: no crea clientes; el revisor tampoco.
        assertThat(b.apiAsistente.post("/api/v1/clientes", BufetePrueba.clienteJson("Ana", "Lopez", 2)).status()).isEqualTo(403);
        assertThat(b.apiAuditor.post("/api/v1/clientes", BufetePrueba.clienteJson("Ana", "Lopez", 2)).status()).isEqualTo(403);
        // Un abogado no puede registrar un cliente a nombre de otro abogado.
        Map<String, Object> aNombreDeOtro = BufetePrueba.clienteJson("Ana", "Lopez", 2);
        aNombreDeOtro.put("abogadoTitularId", b.abg2.id().toString());
        assertThat(b.api1.post("/api/v1/clientes", aNombreDeOtro).status()).isEqualTo(403);
    }

    @Test
    void elAdministradorRegistraAnombreDeUnAbogadoConIdoneidadYSoloVeFichaMinima() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Alta Admin");
        Map<String, Object> cuerpo = BufetePrueba.clienteJson("Luis", "Paz", 2);
        cuerpo.put("abogadoTitularId", b.abg2.id().toString());
        Resp r = b.apiAdmin.post("/api/v1/clientes", cuerpo);
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        assertThat(r.json().path("fichaCompleta").asBoolean(true)).isFalse();
        assertThat(r.body()).doesNotContain(cuerpo.get("pasaporte").toString());
        assertThat(r.json().path("titularId").asText()).isEqualTo(b.abg2.id().toString());

        // Un titular sin idoneidad vigente es rechazado (D01), tambien por el servicio.
        UUID sinIdoneidad = escenario().crearMiembro(b.id, "sin", pa.tramites.portal.seguridad.Rol.ABOGADO).id();
        Map<String, Object> otro = BufetePrueba.clienteJson("Eva", "Rios", 2);
        otro.put("abogadoTitularId", sinIdoneidad.toString());
        Resp rechazo = b.apiAdmin.post("/api/v1/clientes", otro);
        assertThat(rechazo.status()).isEqualTo(422);
        assertThat(rechazo.codigo()).isEqualTo("TITULAR_SIN_IDONEIDAD");
        // Un asistente tampoco puede ser titular.
        otro.put("abogadoTitularId", b.asistente.id().toString());
        assertThat(b.apiAdmin.post("/api/v1/clientes", otro).codigo()).isEqualTo("TITULAR_INVALIDO");
    }
}
