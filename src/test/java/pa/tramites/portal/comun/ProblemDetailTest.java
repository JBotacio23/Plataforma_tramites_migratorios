package pa.tramites.portal.comun;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.postgresql.util.PSQLState;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/** HU-135: errores comprensibles en RFC 7807 con codigo estable; nunca SQL, trazas ni secretos. */
@Tag("HU-135")
@Import(ProblemDetailTest.RutasDePrueba.class)
class ProblemDetailTest extends ApiTestBase {

    /** Cuerpo de prueba. */
    public record Cuerpo(@NotBlank String nombre, @Size(max = 3) String corto) { }

    @TestConfiguration
    @RestController
    @RequestMapping("/api/v1/_prueba")
    public static class RutasDePrueba {

        @GetMapping("/boom")
        public String boom() {
            throw new IllegalStateException("SELECT * FROM portal.miembro WHERE password_hash = 'secreto-interno'");
        }

        @GetMapping("/fk")
        public String fk() {
            throw new DataIntegrityViolationException("violacion en portal.miembro_rol",
                    new PSQLException("detalle interno de tabla", PSQLState.FOREIGN_KEY_VIOLATION));
        }

        @GetMapping("/unico")
        public String unico() {
            throw new DataIntegrityViolationException("duplicado",
                    new PSQLException("detalle interno", PSQLState.UNIQUE_VIOLATION));
        }

        @GetMapping("/check")
        public String check() {
            throw new DataIntegrityViolationException("check",
                    new PSQLException("detalle interno", PSQLState.CHECK_VIOLATION));
        }

        @GetMapping("/rls")
        public String rls() {
            throw new DataIntegrityViolationException("rls",
                    new java.sql.SQLException("new row violates row-level security policy for table \"miembro\"", "42501"));
        }

        @GetMapping("/revision")
        public String revision() {
            throw ApiException.conflictoRevision(7);
        }

        @GetMapping("/limite")
        public String limite() {
            throw ApiException.demasiadasSolicitudes("LIMITE_PROVEEDOR", "Entidad saturada.", 42);
        }

        @PostMapping("/validar")
        public String validar(@Valid @RequestBody Cuerpo cuerpo) {
            return cuerpo.nombre();
        }

        @GetMapping("/entero")
        public String entero(@RequestParam int n) {
            return Integer.toString(n);
        }
    }

    private ApiClient api() {
        Cuenta c = escenario().crearMiembro(escenario().crearBufete("Bufete Errores " + UUID.randomUUID()), "err", Rol.ABOGADO);
        return sesion(c);
    }

    private static void esProblema(Resp r, int estado, String codigo) {
        assertThat(r.status()).as(r.body()).isEqualTo(estado);
        assertThat(r.cabecera("Content-Type")).startsWith("application/problem+json");
        assertThat(r.codigo()).isEqualTo(codigo);
        assertThat(r.json().path("status").asInt()).isEqualTo(estado);
        assertThat(r.json().path("title").asText()).isNotBlank();
        assertThat(r.json().path("detail").asText()).isNotBlank();
        assertThat(r.json().path("type").asText()).startsWith("urn:tramites:error:");
        assertThat(r.json().path("campos").isArray()).isTrue();
        assertThat(r.json().path("correlacion").asText()).matches("[0-9a-f-]{36}").isEqualTo(r.cabecera("X-Correlacion"));
        assertThat(r.body()).doesNotContain("SELECT").doesNotContain("secreto-interno").doesNotContain("portal.miembro")
                .doesNotContain("Exception").doesNotContain("at pa.tramites").doesNotContain("stackTrace")
                .doesNotContain("row-level security").doesNotContain("PSQL");
    }

    @Test
    void errorInesperadoDa500GenericoConCorrelacionSinSqlNiTraza() {
        esProblema(api().get("/api/v1/_prueba/boom"), 500, "ERROR_INTERNO");
    }

    @Test
    void violacionesDeIntegridadSeTraducenSinExponerSql() {
        ApiClient api = api();
        esProblema(api.get("/api/v1/_prueba/fk"), 422, "VINCULO_ENTRE_BUFETES");
        esProblema(api.get("/api/v1/_prueba/unico"), 409, "DUPLICADO");
        esProblema(api.get("/api/v1/_prueba/check"), 422, "DATOS_INVALIDOS");
        esProblema(api.get("/api/v1/_prueba/rls"), 403, "PROHIBIDO");
    }

    @Test
    void conflictoDeRevisionYLimitesLlevanPropiedadesExtraYCabecera() {
        ApiClient api = api();
        Resp conflicto = api.get("/api/v1/_prueba/revision");
        esProblema(conflicto, 409, "CONFLICTO_REVISION");
        assertThat(conflicto.json().path("revisionVigente").asInt()).isEqualTo(7);
        Resp limite = api.get("/api/v1/_prueba/limite");
        esProblema(limite, 429, "LIMITE_PROVEEDOR");
        assertThat(limite.cabecera("Retry-After")).isEqualTo("42");
    }

    @Test
    void validacionDevuelveCamposPorNombre() {
        Resp r = api().post("/api/v1/_prueba/validar", Map.of("nombre", " ", "corto", "demasiado largo"));
        esProblema(r, 422, "VALIDACION");
        assertThat(r.json().path("campos").findValuesAsText("campo")).containsExactlyInAnyOrder("nombre", "corto");
        assertThat(r.json().path("campos").get(0).path("mensaje").asText()).isNotBlank();
    }

    @Test
    void erroresDeProtocoloTienenCodigoEstable() {
        ApiClient api = api();
        esProblema(api.get("/api/v1/_prueba/entero?n=abc"), 400, "PARAMETRO_INVALIDO");
        esProblema(api.get("/api/v1/_prueba/entero"), 400, "PARAMETRO_INVALIDO");
        esProblema(api.enviar("POST", "/api/v1/_prueba/validar", "{roto", true, Map.of()), 400, "CUERPO_INVALIDO");
        esProblema(api.get("/api/v1/_prueba/validar"), 405, "METODO_NO_PERMITIDO");
        esProblema(api.get("/api/v1/ruta-inexistente"), 404, "NO_ENCONTRADO");
        esProblema(api.enviar("POST", "/api/v1/_prueba/validar", "x", true, Map.of("Content-Type", "text/plain")), 415,
                "TIPO_NO_ADMITIDO");
    }

    @Test
    void erroresDeSeguridadTambienSonProblemJson() {
        esProblema(cliente().get("/api/v1/_prueba/boom"), 401, "NO_AUTENTICADO");
        ApiClient api = api();
        esProblema(api.get("/api/v1/equipo/miembros"), 403, "PROHIBIDO");
        esProblema(api.postSinCsrf("/api/v1/auth/logout", null), 403, "CSRF_INVALIDO");
        esProblema(cliente().login("nadie@prueba.invalid", "no-importa-123"), 401, "CREDENCIALES_INVALIDAS");
    }

    @Test
    void traducirBdReconocePorMensajeLasReglasDeLosTriggers() {
        var ultimo = ProblemDetailAdvice.traducirBd(new RuntimeException("x",
                new PSQLException("ERROR: ULTIMO_ADMINISTRADOR: ...", PSQLState.CHECK_VIOLATION)));
        assertThat(ultimo).isPresent();
        assertThat(ultimo.get().codigo()).isEqualTo("ULTIMO_ADMINISTRADOR");
        assertThat(ultimo.get().estado().value()).isEqualTo(409);
        var roles = ProblemDetailAdvice.traducirBd(new PSQLException("ERROR: ROLES_INVALIDOS: ...", PSQLState.CHECK_VIOLATION));
        assertThat(roles.get().codigo()).isEqualTo("ROLES_INVALIDOS");
        assertThat(ProblemDetailAdvice.traducirBd(new IllegalStateException("otra cosa"))).isEmpty();
        assertThat(ProblemDetailAdvice.traducirBd(new PSQLException("x", PSQLState.CONNECTION_FAILURE))).isEmpty();
    }
}
