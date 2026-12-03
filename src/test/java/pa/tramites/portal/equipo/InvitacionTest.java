package pa.tramites.portal.equipo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/** HU-158: invitar integrante del bufete (un solo uso, caduca, token solo en el enlace mostrado una vez). */
@Tag("HU-158")
class InvitacionTest extends ApiTestBase {

    private static final String CLAVE_NUEVA = "Nueva-Clave-Segura-2026";

    private record Contexto(UUID bufete, Cuenta admin, ApiClient api) { }

    private Contexto nuevoBufete() {
        UUID bufete = escenario().crearBufete("Bufete Invitaciones " + UUID.randomUUID());
        Cuenta admin = escenario().crearMiembro(bufete, "admin", Rol.ADMINISTRADOR);
        return new Contexto(bufete, admin, sesion(admin));
    }

    private static String token(String enlace) {
        return enlace.substring(enlace.indexOf("token=") + 6);
    }

    private static String correoNuevo() {
        return "invitado-" + UUID.randomUUID().toString().substring(0, 8) + "@prueba.invalid";
    }

    private JsonNode invitar(Contexto c, String email, String... roles) {
        Resp r = c.api().post("/api/v1/equipo/invitaciones", Map.of("email", email, "roles", List.of(roles)));
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        return r.json();
    }

    @Test
    void crearMuestraEnlaceUnaVezYGuardaSoloHashYCopiaCifrada() {
        Contexto c = nuevoBufete();
        String email = correoNuevo();
        JsonNode inv = invitar(c, email, "ABOGADO");
        assertThat(inv.path("enlace").asText()).contains("/invitacion?token=");
        assertThat(inv.path("roles").get(0).asText()).isEqualTo("ABOGADO");
        OffsetDateTime expira = OffsetDateTime.parse(inv.path("expiraEn").asText());
        assertThat(expira).isBefore(OffsetDateTime.now().plusDays(7)).isAfter(OffsetDateTime.now().plusDays(1));

        String token = token(inv.path("enlace").asText());
        // Solo existe el SHA-256 del token; el token no aparece en ninguna columna de la invitacion.
        assertThat(Escenario.contar("select count(*) from portal.invitacion where token_hash = digest(?, 'sha256')", token))
                .isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.invitacion i where i::text like '%' || ? || '%'", token)).isZero();
        // El mensaje saliente guarda el enlace CIFRADO: el token no se ve en claro.
        assertThat(Escenario.contar("select count(*) from portal.mensaje_saliente where bufete_id = ? "
                + "and position(convert_to(?, 'UTF8') in enlace_cifrado) > 0", c.bufete(), token)).isZero();
        assertThat(Escenario.contar("select count(*) from portal.mensaje_saliente where bufete_id = ? and tipo = 'INVITACION' "
                + "and entregado_via = 'PANTALLA'", c.bufete())).isEqualTo(1);

        // El listado jamas devuelve el token ni el enlace.
        Resp lista = c.api().get("/api/v1/equipo/invitaciones");
        assertThat(lista.status()).isEqualTo(200);
        assertThat(lista.body()).doesNotContain(token).doesNotContain("enlace");
        assertThat(lista.json().get(0).path("estado").asText()).isEqualTo("PENDIENTE");
    }

    @Test
    void consultarYAceptarCreanLaCuentaYElTokenSeUsaUnaSolaVez() {
        Contexto c = nuevoBufete();
        String email = correoNuevo();
        String token = token(invitar(c, email, "ABOGADO", "REVISOR").path("enlace").asText());

        ApiClient anonimo = cliente();
        Resp publica = anonimo.get("/api/v1/invitaciones/" + token);
        assertThat(publica.status()).isEqualTo(200);
        assertThat(publica.json().path("bufete").asText()).startsWith("Bufete Invitaciones");
        assertThat(publica.json().path("email").asText()).isEqualTo(email);
        assertThat(publica.json().path("roles")).hasSize(2);

        Resp debil = anonimo.post("/api/v1/invitaciones/" + token + "/aceptar",
                Map.of("nombreCompleto", "Nuevo Integrante", "clave", "corta"));
        assertThat(debil.status()).isEqualTo(422);
        assertThat(debil.codigo()).isEqualTo("CLAVE_DEBIL");
        assertThat(anonimo.get("/api/v1/invitaciones/" + token).status()).as("clave debil no consume el token").isEqualTo(200);

        Resp ok = anonimo.post("/api/v1/invitaciones/" + token + "/aceptar",
                Map.of("nombreCompleto", "Nuevo Integrante", "clave", CLAVE_NUEVA));
        assertThat(ok.status()).as(ok.body()).isEqualTo(201);

        Resp login = cliente().login(email, CLAVE_NUEVA);
        assertThat(login.status()).isEqualTo(200);
        assertThat(login.json().at("/sesion/roles").toString()).contains("ABOGADO").contains("REVISOR");
        assertThat(login.json().at("/sesion/bufete/id").asText()).isEqualTo(c.bufete().toString());

        // Un solo uso: segundo intento y consulta posterior responden igual que un token inexistente.
        Resp repetido = anonimo.post("/api/v1/invitaciones/" + token + "/aceptar",
                Map.of("nombreCompleto", "Otro Intento", "clave", CLAVE_NUEVA + "x"));
        assertThat(repetido.status()).isEqualTo(404);
        assertThat(repetido.codigo()).isEqualTo("INVITACION_INVALIDA");
        Resp inexistente = anonimo.get("/api/v1/invitaciones/" + UUID.randomUUID());
        assertThat(inexistente.status()).isEqualTo(404);
        assertThat(anonimo.get("/api/v1/invitaciones/" + token).codigo()).isEqualTo("INVITACION_INVALIDA");

        assertThat(c.api().get("/api/v1/equipo/invitaciones").json().get(0).path("estado").asText()).isEqualTo("ACEPTADA");
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ? and accion in "
                + "('INVITACION_CREADA','INVITACION_ACEPTADA','MIEMBRO_CREADO')", c.bufete())).isEqualTo(3);
    }

    @Test
    void invitacionVencidaNoSePuedeUsarYSeInformaCaducada() {
        Contexto c = nuevoBufete();
        JsonNode inv = invitar(c, correoNuevo(), "AUDITOR");
        String token = token(inv.path("enlace").asText());
        Escenario.ejecutar("update portal.invitacion set expira_en = now() - interval '1 minute' where invitacion_id = ?::uuid",
                inv.path("id").asText());
        ApiClient anonimo = cliente();
        assertThat(anonimo.get("/api/v1/invitaciones/" + token).status()).isEqualTo(404);
        assertThat(anonimo.post("/api/v1/invitaciones/" + token + "/aceptar",
                Map.of("nombreCompleto", "Tarde", "clave", CLAVE_NUEVA)).status()).isEqualTo(404);
        Resp lista = c.api().get("/api/v1/equipo/invitaciones?estado=CADUCADA");
        assertThat(lista.json()).hasSize(1);
        // Caducada deja de bloquear una nueva invitacion al mismo correo.
        assertThat(c.api().post("/api/v1/equipo/invitaciones",
                Map.of("email", inv.path("email").asText(), "roles", List.of("AUDITOR"))).status())
                .as("la vencida no impide reinvitar")
                .isEqualTo(201);
    }

    @Test
    void revocarImpideAceptarYNoSePuedeRevocarDosVeces() {
        Contexto c = nuevoBufete();
        JsonNode inv = invitar(c, correoNuevo(), "ASISTENTE");
        String token = token(inv.path("enlace").asText());
        assertThat(c.api().delete("/api/v1/equipo/invitaciones/" + inv.path("id").asText()).status()).isEqualTo(204);
        assertThat(cliente().get("/api/v1/invitaciones/" + token).status()).isEqualTo(404);
        assertThat(c.api().delete("/api/v1/equipo/invitaciones/" + inv.path("id").asText()).status()).isEqualTo(409);
        assertThat(c.api().get("/api/v1/equipo/invitaciones?estado=REVOCADA").json()).hasSize(1);
        assertThat(c.api().delete("/api/v1/equipo/invitaciones/" + UUID.randomUUID()).status()).isEqualTo(404);
    }

    @Test
    void duplicadosYCombinacionesInvalidasSeRechazan() {
        Contexto c = nuevoBufete();
        String email = correoNuevo();
        invitar(c, email, "ABOGADO");
        Resp dup = c.api().post("/api/v1/equipo/invitaciones", Map.of("email", email, "roles", List.of("ABOGADO")));
        assertThat(dup.status()).isEqualTo(409);
        assertThat(dup.codigo()).isEqualTo("INVITACION_PENDIENTE");
        Resp yaMiembro = c.api().post("/api/v1/equipo/invitaciones",
                Map.of("email", c.admin().email(), "roles", List.of("ABOGADO")));
        assertThat(yaMiembro.status()).isEqualTo(409);
        assertThat(yaMiembro.codigo()).isEqualTo("EMAIL_NO_DISPONIBLE");

        for (List<String> roles : List.of(List.of("ASISTENTE", "ABOGADO"), List.of("AUDITOR", "ADMINISTRADOR"),
                List.of("REVISOR"), List.of("PROVEEDOR"))) {
            Resp r = c.api().post("/api/v1/equipo/invitaciones", Map.of("email", correoNuevo(), "roles", roles));
            assertThat(r.status()).as("roles %s", roles).isEqualTo(422);
            assertThat(r.codigo()).isEqualTo("ROLES_INVALIDOS");
        }
        Resp sinRoles = c.api().post("/api/v1/equipo/invitaciones", Map.of("email", correoNuevo(), "roles", List.of()));
        assertThat(sinRoles.status()).isEqualTo(422);
        Resp rolInexistente = c.api().post("/api/v1/equipo/invitaciones",
                Map.of("email", correoNuevo(), "roles", List.of("SOCIO")));
        assertThat(rolInexistente.status()).isEqualTo(400);
    }

    @Test
    void correoYaUsadoEnOtroBufeteImpideCompletarLaInvitacionSinRevelarDetalles() {
        Contexto c = nuevoBufete();
        Cuenta ajena = escenario().crearMiembro(escenario().crearBufete("Otro " + UUID.randomUUID()), "ajeno", Rol.ABOGADO);
        String token = token(invitar(c, ajena.email(), "ABOGADO").path("enlace").asText());
        Resp r = cliente().post("/api/v1/invitaciones/" + token + "/aceptar",
                Map.of("nombreCompleto", "Quien Sea", "clave", CLAVE_NUEVA));
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.codigo()).isEqualTo("EMAIL_NO_DISPONIBLE");
        assertThat(r.body()).doesNotContain("Otro ");
        assertThat(cliente().get("/api/v1/invitaciones/" + token).status()).as("sigue pendiente").isEqualTo(200);
    }

    @Test
    void soloElAdministradorGestionaInvitaciones() {
        Contexto c = nuevoBufete();
        Cuenta abogado = escenario().crearMiembro(c.bufete(), "abg", Rol.ABOGADO);
        ApiClient api = sesion(abogado);
        assertThat(api.post("/api/v1/equipo/invitaciones", Map.of("email", correoNuevo(), "roles", List.of("ABOGADO"))).status())
                .isEqualTo(403);
        assertThat(api.get("/api/v1/equipo/invitaciones").status()).isEqualTo(403);
        assertThat(api.delete("/api/v1/equipo/invitaciones/" + UUID.randomUUID()).status()).isEqualTo(403);
    }

    @Test
    void invitacionDeOtroBufeteNoSePuedeRevocarNiVer() {
        Contexto a = nuevoBufete();
        Contexto b = nuevoBufete();
        JsonNode invA = invitar(a, correoNuevo(), "ABOGADO");
        assertThat(b.api().delete("/api/v1/equipo/invitaciones/" + invA.path("id").asText()).status()).isEqualTo(404);
        assertThat(b.api().get("/api/v1/equipo/invitaciones").json()).isEmpty();
    }
}
