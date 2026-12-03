package pa.tramites.portal.catalogo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.testsupport.AccesoSql;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.CatalogoFixture;
import pa.tramites.portal.testsupport.Escenario;

/**
 * HU-057 (mantener fuentes de requisitos): la consola del proveedor crea borradores, los edita y los publica SOLO con
 * fuente, fecha de revision y aprobador; todo queda en la bitacora; una version publicada es inmutable.
 */
@Tag("HU-057")
class CatalogoPublicarExigeFuenteTest extends ApiTestBase {

    private ApiClient proveedor() {
        return sesion(escenario().crearProveedor("prv"));
    }

    @Test
    void soloElProveedorAdministraElCatalogo() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Catalogo Roles");
        short mod = CatalogoFixture.modalidadPublicada("ROLES");
        UUID version = CatalogoFixture.versionPublicada(mod);
        for (ApiClient api : new ApiClient[] {b.api1, b.apiAdmin, b.apiAsistente, b.apiRevisor, b.apiAuditor}) {
            assertThat(api.post("/api/v1/proveedor/catalogo/modalidades/" + mod + "/versiones", null).status()).isEqualTo(403);
            assertThat(api.put("/api/v1/proveedor/catalogo/versiones/" + version, Map.of()).status()).isEqualTo(403);
            assertThat(api.post("/api/v1/proveedor/catalogo/versiones/" + version + "/publicar", Map.of()).status()).isEqualTo(403);
            assertThat(api.post("/api/v1/proveedor/catalogo/versiones/" + version + "/retirar", null).status()).isEqualTo(403);
            assertThat(api.get("/api/v1/proveedor/catalogo/versiones/" + version + "/cambios").status()).isEqualTo(403);
        }
        assertThat(cliente().post("/api/v1/proveedor/catalogo/modalidades/" + mod + "/versiones", null).status()).isIn(401, 403);
    }

    @Test
    void publicarExigeFuenteFechaYAprobadorYRetiraLaVersionAnterior() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Catalogo Publica");
        ApiClient prv = proveedor();
        short mod = CatalogoFixture.modalidadPublicada("PUB");
        UUID v1 = CatalogoFixture.versionPublicada(mod);

        // CAT-07: borrador v2 con copia del contenido vigente.
        Resp creada = prv.post("/api/v1/proveedor/catalogo/modalidades/" + mod + "/versiones", null);
        assertThat(creada.status()).as(creada.body()).isEqualTo(201);
        UUID v2 = UUID.fromString(creada.json().path("id").asText());
        assertThat(creada.json().path("numero").asInt()).isEqualTo(2);
        assertThat(creada.json().path("estado").asText()).isEqualTo("BORRADOR_A_VALIDAR");
        JsonNode copia = prv.get("/api/v1/catalogo/formularios/" + v2).json();
        assertThat(copia.path("secciones").get(0).path("campos")).hasSize(1);
        assertThat(copia.path("requisitos")).hasSize(1);
        // Un borrador del proveedor NO es visible para el bufete (RLS) ni aparece en sus versiones.
        assertThat(b.api1.get("/api/v1/catalogo/formularios/" + v2).status()).isEqualTo(404);
        assertThat(b.api1.get("/api/v1/catalogo/modalidades/" + mod + "/versiones").json()).hasSize(1);
        assertThat(prv.get("/api/v1/catalogo/modalidades/" + mod + "/versiones").json()).hasSize(2);

        // Sin fuente / fecha / aprobador: 422 con el detalle por campo.
        Resp sinNada = prv.post("/api/v1/proveedor/catalogo/versiones/" + v2 + "/publicar", Map.of("aValidar", false));
        assertThat(sinNada.status()).isEqualTo(422);
        assertThat(sinNada.codigo()).isEqualTo("CATALOGO_FUENTE_REQUERIDA");
        assertThat(sinNada.json().path("campos")).hasSize(3);
        assertThat(prv.post("/api/v1/proveedor/catalogo/versiones/" + v2 + "/publicar",
                Map.of("fuente", "  ", "fechaRevision", "2026-10-01", "aprobador", "Alguien")).codigo())
                .isEqualTo("CATALOGO_FUENTE_REQUERIDA");
        assertThat(prv.post("/api/v1/proveedor/catalogo/versiones/" + v2 + "/publicar",
                Map.of("fuente", "Ficha", "fechaRevision", "2999-01-01", "aprobador", "Alguien")).status()).isEqualTo(422);
        // La v1 sigue publicada: nada cambio por los intentos fallidos.
        assertThat(Escenario.escalar("select estado from catalogo.formulario_version where formulario_version_id = ?", v1))
                .isEqualTo("PUBLICADA");

        // Contenido invalido en la edicion (clave repetida, parametro que no es campo): 422 con el detalle.
        Map<String, Object> mala = CatalogoFixture.edicionValida("Ficha oficial SNM 2026");
        mala.put("campos", List.of(
                Map.of("seccion", "COMUN", "clave", "nombres", "etiqueta", "A", "tipo", "TEXTO", "orden", 1),
                Map.of("seccion", "COMUN", "clave", "nombres", "etiqueta", "B", "tipo", "TEXTO", "orden", 2)));
        Resp invalida = prv.put("/api/v1/proveedor/catalogo/versiones/" + v2, mala);
        assertThat(invalida.status()).isEqualTo(422);
        assertThat(invalida.codigo()).isEqualTo("CATALOGO_CONTENIDO_INVALIDO");
        assertThat(invalida.json().path("campos").size()).isGreaterThanOrEqualTo(2);

        // Edicion valida y publicacion completa.
        Resp edicion = prv.put("/api/v1/proveedor/catalogo/versiones/" + v2, CatalogoFixture.edicionValida("Ficha oficial SNM 2026"));
        assertThat(edicion.status()).as(edicion.body()).isEqualTo(200);
        assertThat(edicion.json().path("fuente").asText()).isEqualTo("Ficha oficial SNM 2026");
        Resp pub = prv.post("/api/v1/proveedor/catalogo/versiones/" + v2 + "/publicar",
                Map.of("fuente", "Ficha oficial SNM 2026", "fuenteUrl", "https://fuente.invalid/ficha",
                        "fechaRevision", "2026-10-01", "aprobador", "Revisor del proveedor", "aValidar", false));
        assertThat(pub.status()).as(pub.body()).isEqualTo(200);
        assertThat(pub.json().path("estado").asText()).isEqualTo("PUBLICADA");
        assertThat(pub.json().path("aValidar").asBoolean(true)).isFalse();
        assertThat(Escenario.escalar("select estado from catalogo.formulario_version where formulario_version_id = ?", v1))
                .isEqualTo("RETIRADA");
        JsonNode lista = b.api1.get("/api/v1/catalogo/modalidades").json();
        boolean ok = false;
        for (JsonNode m : lista) {
            if (m.path("id").asInt() == mod) {
                assertThat(m.path("versionPublicadaNumero").asInt()).isEqualTo(2);
                assertThat(m.path("aValidar").asBoolean(true)).isFalse();
                ok = true;
            }
        }
        assertThat(ok).isTrue();
        assertThat(b.api1.get("/api/v1/catalogo/modalidades/" + mod + "/versiones").json()).hasSize(2);

        // Bitacora CAT-11: crear, editar (x2 intentos validos: 1) y publicar con fuente, fecha y aprobador.
        JsonNode cambios = prv.get("/api/v1/proveedor/catalogo/versiones/" + v2 + "/cambios").json();
        assertThat(cambios.toString()).contains("PUBLICAR").contains("EDITAR").contains("CREAR");
        assertThat(cambios.get(0).path("accion").asText()).isEqualTo("PUBLICAR");
        assertThat(cambios.get(0).path("fuente").asText()).isEqualTo("Ficha oficial SNM 2026");
        assertThat(cambios.get(0).path("aprobador").asText()).isEqualTo("Revisor del proveedor");
        assertThat(cambios.get(0).path("fechaRevision").asText()).isEqualTo("2026-10-01");
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where objeto_id = ? "
                + "and accion = 'CATALOGO_VERSION_PUBLICADA' and bufete_id is null", v2)).isEqualTo(1);
    }

    @Test
    void unaVersionPublicadaEsInmutableYSeRetiraSinBorrarLaHistoria() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Catalogo Inmutable");
        ApiClient prv = proveedor();
        short mod = CatalogoFixture.modalidadPublicada("INM");
        UUID v1 = CatalogoFixture.versionPublicada(mod);

        Resp edit = prv.put("/api/v1/proveedor/catalogo/versiones/" + v1, CatalogoFixture.edicionValida("Cambio ilegal"));
        assertThat(edit.status()).isEqualTo(409);
        assertThat(edit.codigo()).isEqualTo("CATALOGO_INMUTABLE");
        assertThat(prv.post("/api/v1/proveedor/catalogo/versiones/" + v1 + "/publicar",
                Map.of("fuente", "x", "fechaRevision", "2026-10-01", "aprobador", "y")).codigo()).isEqualTo("CATALOGO_INMUTABLE");

        // Defensa en BD, incluso con contexto de proveedor: no se modifican hijos ni cabecera de una version publicada.
        var campo = AccesoSql.ejecutarComo(null, "PROVEEDOR",
                "UPDATE catalogo.formulario_campo SET etiqueta = 'hack' WHERE formulario_version_id = ?", v1);
        assertThat(campo.fallo()).isTrue();
        assertThat(campo.mensaje()).contains("CATALOGO_INMUTABLE");
        var borrar = AccesoSql.ejecutarComo(null, "PROVEEDOR",
                "DELETE FROM catalogo.requisito_def WHERE formulario_version_id = ?", v1);
        assertThat(borrar.mensaje()).contains("CATALOGO_INMUTABLE");
        var cabecera = AccesoSql.ejecutarComo(null, "PROVEEDOR",
                "UPDATE catalogo.formulario_version SET fuente = 'hack' WHERE formulario_version_id = ?", v1);
        assertThat(cabecera.mensaje()).contains("CATALOGO_INMUTABLE");
        // Sin contexto de proveedor ni siquiera se puede insertar (RLS).
        var sinProveedor = AccesoSql.ejecutar(b.id, "INSERT INTO catalogo.modalidad (modalidad_id, codigo, nombre, alcance, "
                + "es_residencia, orden) VALUES (31000, 'HACK', 'x', 'NUCLEO', true, 1)");
        assertThat(sinProveedor.fallo()).isTrue();
        // La bitacora es de solo anexado.
        var bitacora = AccesoSql.ejecutarComo(null, "PROVEEDOR", "DELETE FROM catalogo.catalogo_cambio WHERE true");
        assertThat(bitacora.fallo()).isTrue();

        // Retirar: la modalidad deja de ser creable y la version sigue consultable.
        Resp retiro = prv.post("/api/v1/proveedor/catalogo/versiones/" + v1 + "/retirar", Map.of("motivo", "Norma derogada"));
        assertThat(retiro.status()).as(retiro.body()).isEqualTo(200);
        assertThat(retiro.json().path("estado").asText()).isEqualTo("RETIRADA");
        assertThat(prv.post("/api/v1/proveedor/catalogo/versiones/" + v1 + "/retirar", null).codigo()).isEqualTo("CATALOGO_NO_PUBLICADA");
        assertThat(b.api1.get("/api/v1/catalogo/formularios/" + v1).status()).isEqualTo(200);
        UUID cliente = BufetePrueba.cliente(b.api1, "Sin", "Version");
        Resp sinVersion = b.api1.post("/api/v1/expedientes", Map.of("clienteId", cliente.toString(), "modalidadId", mod));
        assertThat(sinVersion.status()).isEqualTo(409);
        assertThat(sinVersion.codigo()).isEqualTo("MODALIDAD_NO_CREABLE");
    }
}
