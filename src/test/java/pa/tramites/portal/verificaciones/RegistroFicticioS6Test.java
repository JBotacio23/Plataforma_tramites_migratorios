package pa.tramites.portal.verificaciones;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.FormularioPrueba;
import pa.tramites.portal.testsupport.Recorrido;

/**
 * Guion de la demo del Sprint 6 por la API, contra el registro ficticio de V16: el mismo expediente da Coincide, luego
 * No coincide al cambiar el nombre, y Sin conexion cuando la entidad simulada falla.
 */
@Tag("HU-072")
@Tag("HU-085")
class RegistroFicticioS6Test extends ApiTestBase {

    private static final String IDENTIDAD = "VER_TE_IDENTIDAD";
    private static final String VINCULO = "VER_TE_VINCULO";
    private static final String DOC_REGISTRADO = "8-888-1001";

    @AfterAll
    static void restaurarConectores() {
        Recorrido.restaurarConectores();
    }

    @Test
    void coincideLuegoNoCoincideAlCambiarElNombreYSinConexionSiLaEntidadFalla() {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        Recorrido r = Recorrido.matrimonio(this, new BufetePrueba(this, escenario(), "Bufete S6"), DOC_REGISTRADO,
                "2025-03-15");
        // Por digito ambas serian No coincide (1 y 5 impares): coinciden porque estan en el registro ficticio.
        JsonNode id = r.comprobarOk(IDENTIDAD);
        assertThat(id.path("estado").asText()).isEqualTo("COINCIDE");
        assertThat(id.path("sello").asText()).isEqualTo("SIMULADO");
        assertThat(r.comprobarOk(VINCULO).path("estado").asText()).isEqualTo("COINCIDE");

        // Cambiar el nombre: la comprobacion anterior se invalida y la nueva no coincide.
        Map<String, Object> datos = FormularioPrueba.matrimonio();
        datos.put("conyuge_documento_id", DOC_REGISTRADO);
        datos.put("fecha_matrimonio", "2025-03-15");
        datos.put("conyuge_nombre", "Otra Persona Distinta");
        FormularioPrueba.guardarOk(r.b.api1, r.expediente, datos);
        JsonNode distinto = r.comprobarOk(IDENTIDAD);
        assertThat(distinto.path("estado").asText()).isEqualTo("NO_COINCIDE");
        assertThat(distinto.path("coincide").asBoolean(true)).isFalse();

        // La entidad simulada falla: Sin conexion con coincide nulo, nunca No coincide.
        datos.put("conyuge_nombre", "Cónyuge TIMEOUT De Prueba");
        FormularioPrueba.guardarOk(r.b.api1, r.expediente, datos);
        JsonNode caida = r.comprobarOk(IDENTIDAD);
        assertThat(caida.path("estado").asText()).isEqualTo("SIN_CONEXION");
        assertThat(caida.path("coincide").isNull()).isTrue();

        // Volver al nombre registrado (sin tildes ni mayusculas): coincide otra vez.
        datos.put("conyuge_nombre", "conyuge de prueba");
        FormularioPrueba.guardarOk(r.b.api1, r.expediente, datos);
        assertThat(r.comprobarOk(IDENTIDAD).path("estado").asText()).isEqualTo("COINCIDE");
    }
}
