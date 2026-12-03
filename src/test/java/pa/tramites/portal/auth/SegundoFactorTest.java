package pa.tramites.portal.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/** HU-165 / HU-166: segundo factor obligatorio, de punta a punta por la API. */
@Tag("HU-165")
@Tag("HU-166")
class SegundoFactorTest extends ApiTestBase {

    private static final String SESION = "/api/v1/auth/sesion";
    private static final String DOS_FA = "/api/v1/auth/2fa/";

    private Cuenta abogado() {
        return escenario().crearMiembro(escenario().crearBufete("Bufete 2FA " + UUID.randomUUID()), "dosfa",
                Rol.ABOGADO);
    }

    private static Resp codigo(ApiClient api, String operacion, String codigo) {
        return api.post(DOS_FA + operacion, Map.of("codigo", codigo));
    }

    /** Un codigo de 6 digitos que NO es valido ahora ni en los pasos vecinos. */
    private static String codigoErroneo(String secreto) {
        List<String> validos = new ArrayList<>();
        for (int d = -60; d <= 60; d += 30) {
            validos.add(pa.tramites.portal.auth.dominio.Totp.codigo(secreto, Instant.now().plusSeconds(d)));
        }
        for (int n = 0; ; n++) {
            String c = String.format("%06d", n);
            if (!validos.contains(c)) {
                return c;
            }
        }
    }

    /** Activa el factor de la cuenta y devuelve los codigos de recuperacion. */
    private List<String> activar(Cuenta c) {
        Resp r = cliente().login(c.email(), c.clave());
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        List<String> codigos = new ArrayList<>();
        r.json().path("codigos").forEach(n -> codigos.add(n.asText()));
        return codigos;
    }

    private ApiClient pendiente(Cuenta c) {
        ApiClient api = cliente();
        assertThat(api.soloClave(c.email(), c.clave()).status()).isEqualTo(200);
        return api;
    }

    @Test
    void conSoloLaClaveNoHaySesionYElPortalExigeActivarElFactor() {
        Cuenta c = abogado();
        ApiClient api = cliente();
        Resp r = api.soloClave(c.email(), c.clave());
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(r.json().path("requiere2fa").asBoolean()).isTrue();
        assertThat(r.json().path("enrolar").asBoolean()).isTrue();
        assertThat(r.json().has("sesion")).isFalse();

        for (String ruta : new String[] {SESION, "/api/v1/clientes", "/api/v1/expedientes", "/api/v1/auth/sesiones"}) {
            Resp bloqueada = api.get(ruta);
            assertThat(bloqueada.status()).as(ruta).isEqualTo(403);
            assertThat(bloqueada.codigo()).as(ruta).isEqualTo("ENROLAMIENTO_2FA_REQUERIDO");
        }
        // Sin haber generado el QR no se puede activar.
        assertThat(codigo(api, "activar", "123456").codigo()).isEqualTo("SIN_ENROLAMIENTO");
    }

    @Test
    void activarVerificaElCodigoEntregaDiezCodigosYGuardaElSecretoCifrado() {
        Cuenta c = abogado();
        ApiClient api = pendiente(c);
        Resp qr = api.post(DOS_FA + "enrolar", Map.of());
        assertThat(qr.status()).as(qr.body()).isEqualTo(200);
        String secreto = qr.json().path("secreto").asText();
        assertThat(qr.json().path("qr").asText()).startsWith("data:image/svg+xml;base64,");
        assertThat(Escenario.contar("SELECT count(*) FROM portal.miembro WHERE usuario_id = ? AND mfa_activo",
                c.id())).as("enrolar no activa").isZero();

        Resp mal = codigo(api, "activar", codigoErroneo(secreto));
        assertThat(mal.status()).as(mal.body()).isEqualTo(422);
        assertThat(mal.codigo()).isEqualTo("CODIGO_INCORRECTO");
        assertThat(api.get(SESION).status()).isEqualTo(403);

        Resp ok = codigo(api, "activar", ApiClient.codigoAhora(secreto));
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(ok.json().path("codigos")).hasSize(10);
        assertThat(ok.json().at("/sesion/email").asText()).isEqualTo(c.email());
        assertThat(api.get(SESION).status()).isEqualTo(200);

        assertThat(Escenario.contar("SELECT count(*) FROM portal.miembro WHERE usuario_id = ? AND mfa_activo"
                + " AND position(convert_to(?, 'UTF8') in mfa_secreto_cifrado) = 0", c.id(), secreto)).isEqualTo(1);
        assertThat(Escenario.contar("SELECT count(*) FROM portal.mfa_codigo_recuperacion WHERE sujeto_id = ?"
                + " AND usado_en IS NULL", c.id())).isEqualTo(10);
        assertThat(Escenario.contar("SELECT count(*) FROM portal.auditoria_evento WHERE actor_id = ?"
                + " AND (detalle::text LIKE '%' || ? || '%')", c.id(), secreto)).as("secreto fuera de auditoria").isZero();
    }

    @Test
    void elSiguienteIngresoPideCodigoYUnCodigoNoSirveDosVeces() {
        Cuenta c = abogado();
        activar(c);
        String secreto = ApiClient.secreto2fa(c.email());
        ApiClient api = pendiente(c);
        Resp sinCodigo = api.get(SESION);
        assertThat(sinCodigo.codigo()).isEqualTo("SEGUNDO_FACTOR_REQUERIDO");
        // Con solo la clave no se puede sustituir el factor ya activo.
        assertThat(api.post(DOS_FA + "enrolar", Map.of()).status()).isEqualTo(401);

        // El paso usado al activar ya esta consumido: se pide el siguiente (dentro de la tolerancia).
        String nuevo = pa.tramites.portal.auth.dominio.Totp.codigo(secreto, Instant.now().plusSeconds(30));
        assertThat(codigo(api, "verificar", nuevo).status()).isEqualTo(200);
        assertThat(api.get(SESION).status()).isEqualTo(200);

        Resp repetido = codigo(pendiente(c), "verificar", nuevo);
        assertThat(repetido.status()).as(repetido.body()).isEqualTo(422);
    }

    @Test
    void unCodigoDeRecuperacionEntraUnaSolaVez() {
        Cuenta c = abogado();
        String uno = activar(c).get(0);
        ApiClient api = pendiente(c);
        Resp r = codigo(api, "recuperar", uno.toLowerCase().replace("-", " "));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(r.json().path("codigosRestantes").asInt()).isEqualTo(9);
        assertThat(api.get(SESION).status()).isEqualTo(200);

        assertThat(codigo(pendiente(c), "recuperar", uno).codigo()).isEqualTo("CODIGO_INCORRECTO");
    }

    @Test
    void repetirLaClaveNoReiniciaElBloqueoDelCodigo() {
        Cuenta c = abogado();
        activar(c);
        String secreto = ApiClient.secreto2fa(c.email());
        ApiClient api = pendiente(c);
        for (int i = 0; i < 4; i++) {
            assertThat(codigo(api, "verificar", codigoErroneo(secreto)).status()).as("fallo %d", i + 1).isEqualTo(422);
        }
        // Volver a escribir la clave correcta NO reinicia el contador: el quinto fallo bloquea.
        api = pendiente(c);
        Resp quinto = codigo(api, "verificar", codigoErroneo(secreto));
        assertThat(quinto.status()).as(quinto.body()).isEqualTo(429);
        assertThat(cliente().soloClave(c.email(), c.clave()).status()).isEqualTo(429);
        Escenario.liberarPaso2faPublico(c.email());
        assertThat(codigo(api, "verificar", ApiClient.codigoAhora(secreto)).status()).isEqualTo(429);
    }

    @Test
    void sinEstadoPendienteLosPasosDel2faNoSirven() {
        for (String operacion : new String[] {"verificar", "recuperar", "activar"}) {
            ApiClient api = cliente();
            api.get("/api/v1/auth/csrf");
            assertThat(codigo(api, operacion, "123456").status()).as(operacion).isEqualTo(401);
        }
    }

    @Test
    void cambiarLaClaveInvalidaElEstadoPendiente() {
        Cuenta c = abogado();
        activar(c);
        ApiClient api = pendiente(c);
        Escenario.ejecutar("UPDATE portal.miembro SET password_hash = ? WHERE usuario_id = ?",
                escenario().hashDeClave() + "x", c.id());
        assertThat(codigo(api, "verificar", ApiClient.codigoAhora(ApiClient.secreto2fa(c.email()))).status())
                .isEqualTo(401);
    }

    @Test
    void elAdministradorRestableceAOtroDeSuBufeteYSeCierranSusSesiones() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Reset A");
        BufetePrueba otro = new BufetePrueba(this, escenario(), "Bufete Reset B");
        String ruta = "/api/v1/equipo/miembros/%s/restablecer-2fa";
        Map<String, String> motivo = Map.of("motivo", "Perdió el teléfono", "evidencia", "Videollamada con documento");

        assertThat(b.api1.post(ruta.formatted(b.abg2.id()), motivo).status()).as("abogado").isEqualTo(403);
        assertThat(otro.apiAdmin.post(ruta.formatted(b.abg2.id()), motivo).status()).as("otro bufete").isEqualTo(404);
        assertThat(b.apiAdmin.post(ruta.formatted(b.admin.id()), motivo).codigo())
                .isEqualTo("AUTORRESTABLECIMIENTO_PROHIBIDO");
        assertThat(b.apiAdmin.post(ruta.formatted(b.abg2.id()), Map.of("motivo", "x", "evidencia", " ")).status())
                .as("sin evidencia").isEqualTo(422);
        assertThat(b.api2.get(SESION).status()).isEqualTo(200);

        Resp ok = b.apiAdmin.post(ruta.formatted(b.abg2.id()), motivo);
        assertThat(ok.status()).as(ok.body()).isEqualTo(204);
        assertThat(b.api2.get(SESION).status()).as("sesion cerrada").isEqualTo(401);
        assertThat(cliente().soloClave(b.abg2.email(), b.abg2.clave()).json().path("enrolar").asBoolean()).isTrue();
        assertThat(Escenario.contar("SELECT count(*) FROM portal.mfa_codigo_recuperacion WHERE sujeto_id = ?"
                + " AND usado_en IS NULL", b.abg2.id())).isZero();
        assertThat(Escenario.contar("SELECT count(*) FROM portal.auditoria_evento WHERE accion = 'MFA_RESTABLECIDO'"
                + " AND bufete_id = ?", b.id)).isEqualTo(1);
    }

    @Test
    void elProveedorSoloRestableceAdministradores() {
        BufetePrueba b = new BufetePrueba(this, escenario(), "Bufete Reset Prov");
        ApiClient proveedor = sesion(escenario().crearProveedor("prov2fa"));
        String ruta = "/api/v1/proveedor/restablecer-2fa";

        Resp abogado = proveedor.post(ruta, Map.of("email", b.abg1.email(), "motivo", "m", "evidencia", "e"));
        assertThat(abogado.status()).as(abogado.body()).isEqualTo(404);
        assertThat(b.apiAdmin.post(ruta, Map.of("email", b.admin.email(), "motivo", "m", "evidencia", "e")).status())
                .as("no es proveedor").isEqualTo(403);

        Resp ok = proveedor.post(ruta, Map.of("email", b.admin.email(), "motivo", "Administrador único sin acceso",
                "evidencia", "Contrato y documento verificados"));
        assertThat(ok.status()).as(ok.body()).isEqualTo(204);
        assertThat(b.apiAdmin.get(SESION).status()).isEqualTo(401);
        assertThat(cliente().soloClave(b.admin.email(), b.admin.clave()).json().path("enrolar").asBoolean()).isTrue();
    }

    @Test
    void conSesionSeRegeneranCodigosYSeCambiaDeDispositivo() {
        Cuenta c = abogado();
        ApiClient api = cliente();
        Resp alta = api.login(c.email(), c.clave());
        String anterior = alta.json().at("/codigos/0").asText();
        String secreto = ApiClient.secreto2fa(c.email());

        Resp malaClave = api.post(DOS_FA + "codigos",
                Map.of("clave", "no-es-la-clave-1", "codigo", ApiClient.codigoAhora(secreto)));
        assertThat(malaClave.status()).isEqualTo(422);

        Escenario.liberarPaso2faPublico(c.email());
        Resp nuevos = api.post(DOS_FA + "codigos", Map.of("clave", c.clave(), "codigo", ApiClient.codigoAhora(secreto)));
        assertThat(nuevos.status()).as(nuevos.body()).isEqualTo(200);
        assertThat(nuevos.json().path("codigos")).hasSize(10).extracting(JsonNode::asText).doesNotContain(anterior);
        assertThat(codigo(pendiente(c), "recuperar", anterior).status()).isEqualTo(422);

        Escenario.liberarPaso2faPublico(c.email());
        Resp qr = api.post(DOS_FA + "dispositivo/enrolar",
                Map.of("clave", c.clave(), "codigo", ApiClient.codigoAhora(secreto)));
        assertThat(qr.status()).as(qr.body()).isEqualTo(200);
        String secretoNuevo = qr.json().path("secreto").asText();
        assertThat(secretoNuevo).isNotEqualTo(secreto);
        assertThat(codigo(api, "dispositivo/activar", codigoErroneo(secretoNuevo)).status()).isEqualTo(422);
        assertThat(codigo(api, "dispositivo/activar", ApiClient.codigoAhora(secretoNuevo)).status()).isEqualTo(200);

        Escenario.liberarPaso2faPublico(c.email());
        assertThat(codigo(pendiente(c), "verificar", ApiClient.codigoAhora(secreto)).status())
                .as("el dispositivo anterior ya no sirve").isEqualTo(422);
        assertThat(codigo(pendiente(c), "verificar", ApiClient.codigoAhora(secretoNuevo)).status()).isEqualTo(200);
    }
}
