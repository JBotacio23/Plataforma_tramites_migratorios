package pa.tramites.portal.verificaciones;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.FormularioPrueba;
import pa.tramites.portal.testsupport.Recorrido;

/**
 * Modalidad de demostracion «Ficha académica» (V17): no es residencia, se puede abrir, guarda un borrador incompleto,
 * adjunta el PDF En revision y la comprobacion del TE compara contra el registro ficticio (guion del Sprint 6).
 */
@Tag("HU-054")
@Tag("HU-058")
@Tag("HU-072")
class FichaAcademicaS6Test extends ApiTestBase {

    private static final String VER = "VER_TE_IDENTIDAD";

    @AfterAll
    static void restaurarConectores() {
        Recorrido.restaurarConectores();
    }

    private static Map<String, Object> ficha(String nombre) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nombre_completo", nombre);
        m.put("documento_id", "8-888-1003");
        m.put("institucion", "Universidad Ficticia de Demostración");
        m.put("programa", "Licenciatura en Derecho (ficticia)");
        m.put("fecha_emision", BufetePrueba.hoy().minusYears(1).toString());
        return m;
    }

    @Test
    void laModalidadEsDeDemostracionNoEsResidenciaYTieneSusDosRequisitos() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Ficha");
        JsonNode lista = b.api1.get("/api/v1/catalogo/modalidades").json();
        JsonNode ficha = null;
        for (JsonNode m : lista) {
            if ("FICHA_ACADEMICA".equals(m.path("codigo").asText())) {
                ficha = m;
            }
        }
        assertThat(ficha).isNotNull();
        assertThat(ficha.path("esResidencia").asBoolean(true)).isFalse();
        assertThat(ficha.path("creable").asBoolean()).isTrue();
        assertThat(ficha.path("nombre").asText()).containsIgnoringCase("demostración")
                .doesNotContainIgnoringCase("residencia");
        JsonNode detalle = b.api1.get("/api/v1/catalogo/modalidades/" + ficha.path("id").asInt()).json();
        assertThat(detalle.path("requisitos")).hasSize(2);
    }

    @Test
    void recorridoDeLaDemoBorradorPdfEnRevisionCoincideYNoCoincide() {
        Recorrido.conectores(this, "SIMULADO", 8000, 3, 1000);
        Recorrido r = Recorrido.fichaAcademica(this, new BufetePrueba(this, escenario(), "Bufete Ficha Demo"));

        // HU-054: borrador incompleto se guarda y conserva lo escrito.
        Map<String, Object> incompleto = new LinkedHashMap<>();
        incompleto.put("nombre_completo", "Carlos Andrés Mendoza Vega");
        FormularioPrueba.guardarOk(r.b.api1, r.expediente, incompleto);
        assertThat(FormularioPrueba.ver(r.b.api1, r.expediente).toString()).contains("Carlos Andrés Mendoza Vega");

        // HU-058: el PDF queda en el requisito exacto y En revision (adjuntar no lo autentica).
        JsonNode subida = r.subir("DOC_RESPALDO", Map.of());
        assertThat(subida.at("/adjunto/estado").asText()).isEqualTo("EN_REVISION");

        // Datos iguales al registro ficticio: Coincide.
        FormularioPrueba.guardarOk(r.b.api1, r.expediente, ficha("Carlos Andrés Mendoza Vega"));
        JsonNode ok = r.comprobarOk(VER);
        assertThat(ok.path("estado").asText()).isEqualTo("COINCIDE");
        assertThat(ok.path("sello").asText()).isEqualTo("SIMULADO");

        // Cambiar el nombre y reenviar: No coincide.
        FormularioPrueba.guardarOk(r.b.api1, r.expediente, ficha("Carlos Andrés Mendoza Rivas"));
        Resp otra = r.comprobar(VER);
        assertThat(otra.status()).isEqualTo(201);
        assertThat(otra.json().path("estado").asText()).isEqualTo("NO_COINCIDE");
    }
}
