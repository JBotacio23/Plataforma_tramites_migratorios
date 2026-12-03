package pa.tramites.portal.catalogo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/**
 * HU-043 (seleccionar tipo de tramite), HU-044 (requisitos con fuente oficial y fecha o "A validar") y HU-056 (versiones).
 * Siete modalidades: cinco de nucleo publicadas y dos de ampliacion visibles pero no creables.
 */
@Tag("HU-043")
@Tag("HU-044")
@Tag("HU-056")
class CatalogoModalidadesTest extends ApiTestBase {

    private static final String[] SEMBRADAS = {"MATRIMONIO", "PENSIONADO", "EDUCACION", "SOLVENCIA", "VISA_TURISTA",
        "DEPENDIENTE_RESIDENTE_PERM", "PERSONAL_PANAMA_PACIFICO"};

    private Map<String, JsonNode> porCodigo(Resp r) {
        Map<String, JsonNode> m = new HashMap<>();
        for (JsonNode i : r.json()) {
            m.put(i.path("codigo").asText(), i);
        }
        return m;
    }

    @Test
    void sieteModalidadesConAlcanceInsigniasYCreabilidad() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Catalogo");
        Resp r = b.api1.get("/api/v1/catalogo/modalidades");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json().size()).as("siete sembradas (otras pruebas pueden agregar modalidades propias)").isGreaterThanOrEqualTo(7);
        Map<String, JsonNode> m = porCodigo(r);
        for (String nucleo : new String[] {"MATRIMONIO", "PENSIONADO", "EDUCACION", "SOLVENCIA", "VISA_TURISTA"}) {
            assertThat(m.get(nucleo).path("alcance").asText()).isEqualTo("NUCLEO");
            assertThat(m.get(nucleo).path("creable").asBoolean()).as(nucleo).isTrue();
            assertThat(m.get(nucleo).path("aValidar").asBoolean()).as(nucleo).isTrue();
            assertThat(m.get(nucleo).path("insignias").toString()).contains("A_VALIDAR").doesNotContain("AMPLIACION");
            assertThat(m.get(nucleo).path("versionPublicadaId").asText()).isNotBlank();
        }
        for (String ampliacion : new String[] {"DEPENDIENTE_RESIDENTE_PERM", "PERSONAL_PANAMA_PACIFICO"}) {
            assertThat(m.get(ampliacion).path("alcance").asText()).isEqualTo("AMPLIACION");
            assertThat(m.get(ampliacion).path("creable").asBoolean()).as(ampliacion).isFalse();
            assertThat(m.get(ampliacion).path("insignias").toString()).contains("AMPLIACION").contains("A_VALIDAR");
            assertThat(m.get(ampliacion).has("versionPublicadaId")).isFalse();
        }
        // La visa de turista NO es residencia; las demas si.
        assertThat(m.get("VISA_TURISTA").path("esResidencia").asBoolean(true)).isFalse();
        assertThat(m.get("MATRIMONIO").path("esResidencia").asBoolean()).isTrue();
        assertThat(m.get("VISA_TURISTA").path("nombre").asText()).doesNotContainIgnoringCase("residencia")
                .containsIgnoringCase("visa");
        // Cualquier rol con sesion lo lee (revisor, asistente, administrador, auditor); sin sesion, 401.
        assertThat(b.apiAsistente.get("/api/v1/catalogo/modalidades").status()).isEqualTo(200);
        assertThat(b.apiAdmin.get("/api/v1/catalogo/modalidades").status()).isEqualTo(200);
        assertThat(cliente().get("/api/v1/catalogo/modalidades").status()).isEqualTo(401);
    }

    @Test
    void cadaModalidadListaRequisitosConFuenteYFechaOMarcaAValidar() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Catalogo Req");
        Map<String, JsonNode> m = porCodigo(b.api1.get("/api/v1/catalogo/modalidades"));
        for (String codigoSembrado : SEMBRADAS) {
            JsonNode mod = m.get(codigoSembrado);
            Resp d = b.api1.get("/api/v1/catalogo/modalidades/" + mod.path("id").asInt());
            assertThat(d.status()).isEqualTo(200);
            assertThat(d.json().path("aviso").asText()).contains("no interpretación legal");
            JsonNode requisitos = d.json().path("requisitos");
            assertThat(requisitos.size()).as(mod.path("codigo").asText()).isGreaterThanOrEqualTo(2);
            for (JsonNode r : requisitos) {
                // Fuente oficial y fecha de revision presentes y la marca "A validar" (configuracion de demostracion).
                assertThat(r.path("fuente").asText()).isNotBlank();
                assertThat(r.path("fechaRevision").asText()).isNotBlank();
                assertThat(r.path("aValidar").asBoolean()).isTrue();
            }
        }
        // Matrimonio (piloto): 3 documentos y 2 verificaciones TE con parametros minimos.
        JsonNode matrimonio = b.api1.get("/api/v1/catalogo/modalidades/" + m.get("MATRIMONIO").path("id").asInt()).json();
        assertThat(matrimonio.path("requisitos")).hasSize(5);
        JsonNode te = null;
        for (JsonNode r : matrimonio.path("requisitos")) {
            if (r.path("codigo").asText().equals("VER_TE_VINCULO")) {
                te = r;
            }
        }
        assertThat(te).isNotNull();
        assertThat(te.path("tipo").asText()).isEqualTo("VERIFICACION");
        assertThat(te.path("entidad").asText()).isEqualTo("TE");
        assertThat(te.path("verificacionTipo").asText()).isEqualTo("VINCULO_CIVIL");
        assertThat(te.path("parametrosCampos").toString()).contains("conyuge_documento_id").contains("fecha_matrimonio");
        // La ampliacion de Panama Pacifico exige CSS y RP; la de dependiente NO usa CSS (HU-075).
        JsonNode pacifico = b.api1.get("/api/v1/catalogo/modalidades/" + m.get("PERSONAL_PANAMA_PACIFICO").path("id").asInt()).json();
        assertThat(pacifico.path("requisitos").toString()).contains("\"entidad\":\"CSS\"").contains("\"entidad\":\"RP\"");
        JsonNode dependiente = b.api1.get("/api/v1/catalogo/modalidades/" + m.get("DEPENDIENTE_RESIDENTE_PERM").path("id").asInt()).json();
        assertThat(dependiente.path("requisitos").toString()).doesNotContain("CSS");
        assertThat(b.api1.get("/api/v1/catalogo/modalidades/9999").status()).isEqualTo(404);
    }

    @Test
    void esquemaDeFormularioConCamposCondicionalesYSinCamposLaboralesEnEducacion() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Catalogo Form");
        Map<String, JsonNode> m = porCodigo(b.api1.get("/api/v1/catalogo/modalidades"));

        JsonNode solvencia = b.api1.get("/api/v1/catalogo/formularios/" + m.get("SOLVENCIA").path("versionPublicadaId").asText()).json();
        assertThat(solvencia.path("version").path("estado").asText()).isEqualTo("PUBLICADA");
        JsonNode secciones = solvencia.path("secciones");
        assertThat(secciones.get(0).path("codigo").asText()).isEqualTo("COMUN");
        assertThat(secciones.get(0).path("campos")).hasSize(9);
        JsonNode condicional = null;
        for (JsonNode s : secciones) {
            for (JsonNode c : s.path("campos")) {
                if (c.path("clave").asText().equals("deposito_plazo_meses")) {
                    condicional = c;
                }
            }
        }
        assertThat(condicional).isNotNull();
        assertThat(condicional.path("unidad").asText()).isEqualTo("meses");
        assertThat(condicional.path("requeridoSi").path("valor").asText()).isEqualTo("DEPOSITO_PLAZO_FIJO");
        assertThat(condicional.path("visibleSi").path("campo").asText()).isEqualTo("opcion_economica");

        // Educacion: sin campos laborales. Pensionado: importe sin minimo legal (solo > 0).
        JsonNode educacion = b.api1.get("/api/v1/catalogo/formularios/" + m.get("EDUCACION").path("versionPublicadaId").asText()).json();
        java.util.List<String> claves = new java.util.ArrayList<>();
        for (JsonNode s : educacion.path("secciones")) {
            s.path("campos").forEach(c -> claves.add(c.path("clave").asText()));
        }
        assertThat(claves).contains("institucion", "programa", "fecha_fin_estudios")
                .doesNotContain("empleador", "cargo", "fecha_inicio_contrato");
        assertThat(educacion.path("requisitos").toString()).doesNotContain("CONTRATO_LABORAL");
        JsonNode pensionado = b.api1.get("/api/v1/catalogo/formularios/" + m.get("PENSIONADO").path("versionPublicadaId").asText()).json();
        assertThat(pensionado.toString()).contains("\"minNum\":0.01").contains("\"monedaCampo\":\"pension_moneda\"");
        // Version inexistente: 404 uniforme. Los borradores del proveedor no se ven por la API normal.
        assertThat(b.api1.get("/api/v1/catalogo/formularios/" + UUID.randomUUID()).status()).isEqualTo(404);
        assertThat(Escenario.contar("select count(*) from catalogo.formulario_version where estado = 'PUBLICADA'"))
                .isGreaterThanOrEqualTo(5);
    }

    @Test
    void nacionalidadesYTiposDeDocumentoSinVigenciasInventadas() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Catalogo Aux");
        Resp nac = b.api1.get("/api/v1/catalogo/nacionalidades");
        assertThat(nac.json().size()).isGreaterThanOrEqualTo(40);
        assertThat(nac.json().get(0).has("iso3")).isTrue();
        Resp tipos = b.api1.get("/api/v1/catalogo/tipos-documento");
        assertThat(tipos.json()).hasSize(12);
        for (JsonNode t : tipos.json()) {
            assertThat(t.has("vigenciaMeses")).as("vigencias nunca inventadas: " + t.path("codigo").asText()).isFalse();
            assertThat(t.path("aValidar").asBoolean()).isTrue();
        }
        assertThat(tipos.json().toString()).contains("PASAPORTE").contains("PODER_REPRESENTACION");
    }
}
