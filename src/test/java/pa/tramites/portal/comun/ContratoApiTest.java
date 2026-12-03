package pa.tramites.portal.comun;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import pa.tramites.portal.config.ContratoApi;
import pa.tramites.portal.testsupport.ApiTestBase;

/** HU-146: el contrato describe entradas, permisos, errores y estados de TODAS las operaciones de la API. */
@Tag("HU-146")
class ContratoApiTest extends ApiTestBase {

    private static final Pattern CODIGO_EN_FUENTE = Pattern.compile(
            "(?:\\b(?:conflicto|invalido|solicitudInvalida|demasiadasSolicitudes)\\(|HttpStatus\\.[A-Z_]+,)\\s*\"([A-Z][A-Z0-9_]+)\"");

    @Autowired
    ContratoApi contrato;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping rutas;

    private JsonNode documento() {
        var r = cliente().get("/v3/api-docs");
        assertThat(r.status()).isEqualTo(200);
        return r.json() == null ? null : leer(r.body());
    }

    private static JsonNode leer(String json) {
        try {
            return new ObjectMapper().readTree(json);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void cadaOperacionDescribeEntradasPermisosErroresYEstados() {
        List<String> incompletas = new ArrayList<>();
        int[] total = {0};
        documento().path("paths").properties().forEach(ruta -> ruta.getValue().properties().forEach(op -> {
            total[0]++;
            JsonNode o = op.getValue();
            String nombre = op.getKey().toUpperCase() + " " + ruta.getKey();
            List<String> falta = new ArrayList<>();
            if (o.path("summary").asText("").isBlank()) {
                falta.add("resumen");
            }
            if (o.path("x-permisos").asText("").isBlank()) {
                falta.add("permisos");
            }
            if (o.path("x-estados").asText("").isBlank()) {
                falta.add("estados");
            }
            if (o.path("x-errores").isEmpty()) {
                falta.add("errores");
            }
            if (o.path("responses").properties().stream().noneMatch(e -> e.getKey().startsWith("2"))) {
                falta.add("respuesta correcta");
            }
            // Entradas: todo {parametro} de la ruta aparece declarado
            Matcher m = Pattern.compile("\\{([^}]+)}").matcher(ruta.getKey());
            while (m.find()) {
                String parametro = m.group(1);
                boolean declarado = false;
                for (JsonNode p : o.path("parameters")) {
                    declarado |= parametro.equals(p.path("name").asText());
                }
                if (!declarado) {
                    falta.add("entrada " + parametro);
                }
            }
            if (!falta.isEmpty()) {
                incompletas.add(nombre + " sin " + String.join(", ", falta));
            }
        }));
        assertThat(total[0]).isGreaterThanOrEqualTo(150);
        assertThat(incompletas).isEmpty();
    }

    @Test
    void ningunaRutaDeLaApiQuedaFueraDelContrato() {
        JsonNode paths = documento().path("paths");
        List<String> fuera = new ArrayList<>();
        rutas.getHandlerMethods().forEach((info, metodo) -> {
            for (String patron : info.getPatternValues()) {
                if (!patron.startsWith("/api/")) {
                    continue;
                }
                if (!contrato.conoce(metodo)) {
                    fuera.add(ContratoApi.clave(metodo) + " sin entrada en contrato/errores.json "
                            + "(ejecutar qa/contrato/generar-errores.py)");
                }
                info.getMethodsCondition().getMethods().forEach(m -> {
                    if (!paths.path(patron).has(m.name().toLowerCase())) {
                        fuera.add(m + " " + patron + " no aparece en OpenAPI");
                    }
                });
            }
        });
        assertThat(fuera).isEmpty();
    }

    @Test
    void todosLosCodigosDeErrorDelCodigoEstanEnElCatalogo() throws IOException {
        Set<String> catalogo = new TreeSet<>();
        try (var in = getClass().getResourceAsStream("/contrato/errores.json")) {
            new ObjectMapper().readTree(in).path("codigos").fieldNames().forEachRemaining(catalogo::add);
        }
        Set<String> enFuente = new TreeSet<>();
        try (Stream<Path> archivos = Files.walk(Path.of("src/main/java"))) {
            for (Path p : archivos.filter(x -> x.toString().endsWith(".java") && !x.toString().contains("semilla"))
                    .toList()) {
                Matcher m = CODIGO_EN_FUENTE.matcher(Files.readString(p, StandardCharsets.UTF_8));
                while (m.find()) {
                    enFuente.add(m.group(1));
                }
            }
        }
        assertThat(enFuente).isNotEmpty();
        assertThat(catalogo).containsAll(enFuente);
    }

    @Test
    void lasEntradasDeCadaOperacionSonLasDeSuClase() {
        JsonNode documento = documento();
        List<String> distintas = new ArrayList<>();
        int[] revisadas = {0};
        rutas.getHandlerMethods().forEach((info, metodo) -> {
            for (var parametro : metodo.getMethodParameters()) {
                Class<?> tipo = parametro.getParameterType();
                if (!parametro.hasParameterAnnotation(RequestBody.class) || !tipo.isRecord()) {
                    continue;
                }
                Set<String> reales = new TreeSet<>();
                for (var componente : tipo.getRecordComponents()) {
                    reales.add(componente.getName());
                }
                for (String patron : info.getPatternValues()) {
                    info.getMethodsCondition().getMethods().forEach(m -> {
                        String ref = documento.path("paths").path(patron).path(m.name().toLowerCase())
                                .path("requestBody").path("content").path("application/json").path("schema")
                                .path("$ref").asText();
                        Set<String> descritas = new TreeSet<>();
                        documento.path("components").path("schemas")
                                .path(ref.substring(ref.lastIndexOf('/') + 1)).path("properties").fieldNames()
                                .forEachRemaining(descritas::add);
                        revisadas[0]++;
                        if (!reales.equals(descritas)) {
                            distintas.add(m + " " + patron + ": " + reales + " ≠ " + descritas);
                        }
                    });
                }
            }
        });
        assertThat(revisadas[0]).isGreaterThan(40);
        assertThat(distintas).isEmpty();
    }

    @Test
    void losPermisosSalenDeLaMatriz() {
        JsonNode paths = documento().path("paths");
        JsonNode alta = paths.path("/api/v1/clientes").path("post");
        assertThat(alta.path("x-roles").toString()).contains("ABOGADO").doesNotContain("AUDITOR");
        JsonNode catalogo = paths.path("/api/v1/proveedor/catalogo/versiones/{id}/publicar").path("post");
        assertThat(catalogo.path("x-roles").toString()).isEqualTo("[\"PROVEEDOR\"]");
        assertThat(paths.path("/api/v1/auth/login").path("post").path("x-permisos").asText()).startsWith("Pública");
        assertThat(paths.path("/api/v1/auth/2fa/verificar").path("post").path("x-permisos").asText())
                .startsWith("Estado pendiente");
    }
}
