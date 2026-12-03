package pa.tramites.portal.catalogo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.CatalogoFixture;
import pa.tramites.portal.testsupport.Escenario;

/**
 * HU-056 (versionar el catalogo del formulario): el expediente conserva la version fijada al abrirlo aunque el proveedor
 * publique otra; los expedientes nuevos usan la vigente; publicar no modifica ni una fila de los expedientes existentes.
 */
@Tag("HU-056")
class CatalogoNoAlteraExpedientesTest extends ApiTestBase {

    @Test
    void publicarUnaVersionNuevaNoAlteraLosExpedientesYaAbiertos() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Version Fija");
        ApiClient prv = sesion(escenario().crearProveedor("prv"));
        short mod = CatalogoFixture.modalidadPublicada("FIJA");
        UUID v1 = CatalogoFixture.versionPublicada(mod);
        UUID cliente = BufetePrueba.cliente(b.api1, "Version", "Fija");

        JsonNode antes = BufetePrueba.expediente(b.api1, cliente, mod);
        UUID exp1 = UUID.fromString(antes.path("id").asText());
        assertThat(antes.path("formulario").path("id").asText()).isEqualTo(v1.toString());
        assertThat(antes.path("formulario").path("numero").asInt()).isEqualTo(1);
        assertThat(antes.path("requisitos")).hasSize(1);
        long filasAntes = Escenario.contar("select count(*) from portal.requisito_expediente where version_id = "
                + "(select version_actual_id from portal.expediente where expediente_id = ?)", exp1);
        Object revisionAntes = Escenario.escalar("select revision from portal.expediente where expediente_id = ?", exp1);

        // El proveedor publica la version 2 con otros requisitos.
        Resp creada = prv.post("/api/v1/proveedor/catalogo/modalidades/" + mod + "/versiones", null);
        UUID v2 = UUID.fromString(creada.json().path("id").asText());
        assertThat(prv.put("/api/v1/proveedor/catalogo/versiones/" + v2, CatalogoFixture.edicionValida("Ficha nueva")).status())
                .isEqualTo(200);
        assertThat(prv.post("/api/v1/proveedor/catalogo/versiones/" + v2 + "/publicar",
                Map.of("fuente", "Ficha nueva", "fechaRevision", "2026-10-02", "aprobador", "Aprobador", "aValidar", false))
                .status()).isEqualTo(200);

        // El expediente existente sigue con la v1 (ahora RETIRADA) y con sus mismos requisitos; ni su revision cambio.
        JsonNode despues = b.api1.get("/api/v1/expedientes/" + exp1).json();
        assertThat(despues.path("formulario").path("id").asText()).isEqualTo(v1.toString());
        assertThat(despues.path("formulario").path("numero").asInt()).isEqualTo(1);
        assertThat(despues.path("formulario").path("estado").asText()).isEqualTo("RETIRADA");
        assertThat(despues.path("requisitos")).hasSize(1);
        assertThat(Escenario.contar("select count(*) from portal.requisito_expediente where version_id = "
                + "(select version_actual_id from portal.expediente where expediente_id = ?)", exp1)).isEqualTo(filasAntes);
        assertThat(Escenario.escalar("select revision from portal.expediente where expediente_id = ?", exp1)).isEqualTo(revisionAntes);

        // Un expediente nuevo toma la version vigente (v2), con sus 2 requisitos.
        JsonNode nuevo = BufetePrueba.expediente(b.api1, cliente, mod);
        assertThat(nuevo.path("formulario").path("id").asText()).isEqualTo(v2.toString());
        assertThat(nuevo.path("formulario").path("numero").asInt()).isEqualTo(2);
        assertThat(nuevo.path("requisitos")).hasSize(2);
        assertThat(nuevo.path("formulario").path("aValidar").asBoolean(true)).isFalse();

        // El esquema historico (v1) sigue consultable para quien abrio con ella (CAT-03/CAT-06).
        assertThat(b.api1.get("/api/v1/catalogo/formularios/" + v1).json().path("version").path("estado").asText())
                .isEqualTo("RETIRADA");
        assertThat(b.api1.get("/api/v1/catalogo/modalidades/" + mod + "/versiones").json()).hasSize(2);
        // La BD impide reapuntar a otra version un expediente ajeno al bufete (FK) y mantiene la fijada por servicio.
        assertThat(Escenario.escalar("select formulario_version_id from portal.expediente where expediente_id = ?", exp1))
                .isEqualTo(v1);
    }
}
