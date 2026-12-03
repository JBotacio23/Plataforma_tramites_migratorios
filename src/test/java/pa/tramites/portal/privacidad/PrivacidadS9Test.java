package pa.tramites.portal.privacidad;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.privacidad.dominio.ReglasPrivacidad;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.BufetePrueba;
import pa.tramites.portal.testsupport.Escenario;

/**
 * S9: incidentes de seguridad (HU-128), retencion (HU-125) y solicitudes de derechos (HU-126). Solo el administrador
 * escribe; el auditor consulta retencion y solicitudes; los incidentes no admiten datos personales.
 */
@Tag("HU-125")
@Tag("HU-126")
@Tag("HU-128")
class PrivacidadS9Test extends ApiTestBase {

    private static final String INC = "/api/v1/seguridad/incidentes";
    private static final String PRI = "/api/v1/privacidad";

    private BufetePrueba bufete(String nombre) {
        return new BufetePrueba(this, escenario(), nombre);
    }

    private static Map<String, Object> incidente(String descripcion) {
        Map<String, Object> m = new HashMap<>();
        m.put("titulo", "Acceso indebido a carpeta compartida");
        m.put("descripcion", descripcion);
        m.put("impacto", "MEDIO");
        m.put("detectadoEn", OffsetDateTime.now(ZoneOffset.UTC).minusHours(2).toString());
        return m;
    }

    // ===== HU-128 =====

    @Test
    void incidenteRechazaDatosPersonalesYSigueSuCicloSinVolverAtras() {
        BufetePrueba b = bufete("Bufete S9 incidentes");
        Resp conCorreo = b.apiAdmin.post(INC, incidente("Se envió el archivo a cliente.real@example.com por error"));
        assertThat(conCorreo.status()).isEqualTo(422);
        assertThat(conCorreo.codigo()).isEqualTo("DATOS_PERSONALES");
        Resp conCedula = b.apiAdmin.post(INC, incidente("Expuesta la cédula 8-123-4567 en un correo interno"));
        assertThat(conCedula.codigo()).isEqualTo("DATOS_PERSONALES");
        Map<String, Object> futuro = incidente("Descripción sin datos de personas");
        futuro.put("detectadoEn", OffsetDateTime.now(ZoneOffset.UTC).plusDays(2).toString());
        assertThat(b.apiAdmin.post(INC, futuro).codigo()).isEqualTo("FECHA_FUTURA");

        Resp alta = b.apiAdmin.post(INC, incidente("Una carpeta quedó visible para todo el equipo durante una hora"));
        assertThat(alta.status()).as(alta.body()).isEqualTo(201);
        String id = alta.json().path("id").asText();
        assertThat(alta.json().path("estado").asText()).isEqualTo("ABIERTO");
        assertThat(alta.json().at("/responsable/id").asText()).isEqualTo(b.admin.id().toString());
        // La auditoria guarda solo impacto/estado, nunca la descripcion.
        String det = Escenario.escalar("select detalle::text from portal.auditoria_evento where bufete_id = ? "
                + "and accion = 'INCIDENTE_REGISTRADO'", b.id).toString();
        assertThat(det).contains("MEDIO").doesNotContain("carpeta");

        // Solo el administrador; ni el auditor ni un abogado.
        assertThat(b.apiAuditor.get(INC).status()).isEqualTo(403);
        assertThat(b.api1.post(INC, incidente("Intento desde un rol sin permiso")).status()).isEqualTo(403);

        int rev = alta.json().path("revision").asInt();
        Resp sinMedidas = b.apiAdmin.put(INC + "/" + id, Map.of("estado", "CERRADO", "revision", rev));
        assertThat(sinMedidas.codigo()).isEqualTo("MEDIDAS_REQUERIDAS");
        Resp contenido = b.apiAdmin.put(INC + "/" + id, Map.of("estado", "CONTENIDO", "revision", rev));
        assertThat(contenido.status()).as(contenido.body()).isEqualTo(200);
        rev = contenido.json().path("revision").asInt();
        assertThat(b.apiAdmin.put(INC + "/" + id, Map.of("estado", "ABIERTO", "revision", rev)).codigo())
                .isEqualTo("TRANSICION_INVALIDA");
        Resp cerrado = b.apiAdmin.put(INC + "/" + id, Map.of("estado", "CERRADO", "revision", rev,
                "medidas", "Se restringieron los permisos de la carpeta y se revisó el registro de accesos"));
        assertThat(cerrado.status()).as(cerrado.body()).isEqualTo(200);
        assertThat(cerrado.json().path("cerradoEn").asText()).isNotBlank();
        assertThat(b.apiAdmin.put(INC + "/" + id, Map.of("estado", "CERRADO", "revision",
                cerrado.json().path("revision").asInt(), "medidas", "Otro cambio")).codigo()).isEqualTo("INCIDENTE_CERRADO");
    }

    @Test
    void detectorDeDatosPersonalesNoMarcaTextoTecnico() {
        assertThat(ReglasPrivacidad.datosPersonalesEn("Fallo del servidor a las 10:30, versión 2.4")).isEmpty();
        assertThat(ReglasPrivacidad.datosPersonalesEn("Llamar al 6123-4567")).isNotEmpty();
        assertThat(ReglasPrivacidad.datosPersonalesEn("Pasaporte PA1234567 expuesto")).isNotEmpty();
    }

    // ===== HU-126 =====

    @Test
    void solicitudCalculaElPlazoEnDiasHabilesYExigeLegitimacionParaResponder() {
        LocalDate lunes = BufetePrueba.hoy().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
        assertThat(ReglasPrivacidad.venceEnDiasHabiles(lunes, 10)).isEqualTo(lunes.plusWeeks(2));
        LocalDate viernes = lunes.plusDays(4);
        assertThat(ReglasPrivacidad.venceEnDiasHabiles(viernes, 1)).isEqualTo(viernes.plusDays(3));

        BufetePrueba b = bufete("Bufete S9 derechos");
        Map<String, Object> s = new HashMap<>();
        s.put("tipo", "ACCESO");
        s.put("solicitante", "Titular de los datos");
        s.put("legitimacion", "Presentó copia de documento de identidad");
        s.put("legitimacionVerificada", false);
        s.put("recibidaEn", lunes.toString());
        Resp alta = b.apiAdmin.post(PRI + "/solicitudes", s);
        assertThat(alta.status()).as(alta.body()).isEqualTo(201);
        assertThat(alta.json().path("venceEn").asText()).isEqualTo(lunes.plusWeeks(2).toString());
        assertThat(alta.json().path("estado").asText()).isEqualTo("RECIBIDA");
        String id = alta.json().path("id").asText();
        int rev = alta.json().path("revision").asInt();

        // El auditor consulta; no registra ni responde.
        assertThat(b.apiAuditor.get(PRI + "/solicitudes").json()).hasSize(1);
        assertThat(b.apiAuditor.post(PRI + "/solicitudes", s).status()).isEqualTo(403);
        assertThat(b.api1.get(PRI + "/solicitudes").status()).isEqualTo(403);

        Resp sinLegitimar = b.apiAdmin.post(PRI + "/solicitudes/" + id + "/responder",
                Map.of("estado", "RESPONDIDA", "respuesta", "Se entrega copia de los datos", "revision", rev));
        assertThat(sinLegitimar.codigo()).isEqualTo("LEGITIMACION_NO_VERIFICADA");
        Resp ok = b.apiAdmin.post(PRI + "/solicitudes/" + id + "/responder", Map.of("estado", "RESPONDIDA",
                "respuesta", "Se entrega copia de los datos", "legitimacionVerificada", true, "revision", rev));
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(ok.json().path("estado").asText()).isEqualTo("RESPONDIDA");
        assertThat(ok.json().at("/respondidaPor/id").asText()).isEqualTo(b.admin.id().toString());
        assertThat(b.apiAdmin.post(PRI + "/solicitudes/" + id + "/responder", Map.of("estado", "RECHAZADA",
                "respuesta", "x", "revision", ok.json().path("revision").asInt())).codigo()).isEqualTo("SOLICITUD_CERRADA");
        assertThat(Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ? and accion in "
                + "('SOLICITUD_DERECHOS_REGISTRADA', 'SOLICITUD_DERECHOS_RESPONDIDA')", b.id)).isEqualTo(2);
    }

    // ===== HU-125 =====

    @Test
    void retencionSimulaSoloConteosYLaEjecucionNuncaBorraLaAuditoria() {
        BufetePrueba b = bufete("Bufete S9 retencion");
        JsonNode inicial = b.apiAuditor.get(PRI + "/retencion").json();
        assertThat(inicial.path("politicas")).hasSize(5);
        inicial.path("politicas").forEach(p -> assertThat(p.path("definida").asBoolean()).isFalse());
        assertThat(inicial.path("aviso").asText()).contains("a validar");

        assertThat(b.apiAdmin.put(PRI + "/retencion", Map.of("politicas", List.of(Map.of("tipoDato", "NOTIFICACION",
                "accion", "BORRAR")))).codigo()).isEqualTo("PLAZO_REQUERIDO");
        Resp guardar = b.apiAdmin.put(PRI + "/retencion", Map.of("politicas", List.of(
                Map.of("tipoDato", "NOTIFICACION", "accion", "BORRAR", "plazoMeses", 1),
                Map.of("tipoDato", "EXPEDIENTE_CERRADO", "accion", "CONSERVAR_LEGAL", "baseLegal", "A validar"))));
        assertThat(guardar.status()).as(guardar.body()).isEqualTo(200);
        assertThat(b.apiAuditor.put(PRI + "/retencion", Map.of("politicas", List.of(Map.of("tipoDato", "SESION",
                "accion", "BORRAR", "plazoMeses", 1)))).status()).isEqualTo(403);

        long auditoriaAntes = Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ?", b.id);
        Resp simulacro = b.apiAdmin.post(PRI + "/retencion/ejecutar", Map.of());
        assertThat(simulacro.status()).as(simulacro.body()).isEqualTo(200);
        assertThat(simulacro.json().path("simulacro").asBoolean()).isTrue();
        String resumen = simulacro.json().path("resumen").toString();
        assertThat(resumen).contains("SIMULADO").contains("CONSERVAR").contains("SIN_POLITICA");
        Resp real = b.apiAdmin.post(PRI + "/retencion/ejecutar", Map.of("simulacro", false));
        assertThat(real.status()).as(real.body()).isEqualTo(200);
        assertThat(real.json().path("resumen").path("auditoria").asText()).contains("no se modifica");
        long auditoriaDespues = Escenario.contar("select count(*) from portal.auditoria_evento where bufete_id = ?", b.id);
        assertThat(auditoriaDespues).as("la auditoria solo crece").isGreaterThanOrEqualTo(auditoriaAntes + 2);
        assertThat(Escenario.contar("select count(*) from portal.retencion_ejecucion where bufete_id = ?", b.id)).isEqualTo(2);
    }
}
