package pa.tramites.portal.verificaciones;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.integraciones.dominio.ClaseRespuesta;
import pa.tramites.portal.integraciones.dominio.ReglasSimulacion;
import pa.tramites.portal.integraciones.dominio.ReglasSimulacion.Veredicto;
import pa.tramites.portal.integraciones.dominio.RespuestaEntidad;
import pa.tramites.portal.integraciones.dominio.ResultadoTecnico;
import pa.tramites.portal.verificaciones.dominio.ContratoMinimo;

/** Reglas puras de la F7 (sin BD): D06, contrato minimo y adaptadores simulados deterministas. */
@Tag("HU-072")
@Tag("HU-087")
class ReglasPurasF7Test {

    @Test
    void soloUnaRespuestaValidaProduceUnBooleano() {
        assertThat(ClaseRespuesta.de(RespuestaEntidad.ok(Boolean.TRUE, "r"))).isEqualTo(ClaseRespuesta.COINCIDE);
        assertThat(ClaseRespuesta.de(RespuestaEntidad.ok(Boolean.FALSE, "r"))).isEqualTo(ClaseRespuesta.NO_COINCIDE);
        assertThat(ClaseRespuesta.de(RespuestaEntidad.ok(null, "r"))).as("null no es No coincide").isEqualTo(ClaseRespuesta.DESCONOCIDO);
        assertThat(ClaseRespuesta.de(RespuestaEntidad.fallo(ResultadoTecnico.SIN_CONTRATO, "x"))).isEqualTo(ClaseRespuesta.DESCONOCIDO);
        for (ResultadoTecnico t : List.of(ResultadoTecnico.TIMEOUT, ResultadoTecnico.ERROR_RED, ResultadoTecnico.LIMITE_PROVEEDOR,
                ResultadoTecnico.NO_AUTORIZADO)) {
            assertThat(ClaseRespuesta.de(RespuestaEntidad.fallo(t, "x"))).as(t.name()).isEqualTo(ClaseRespuesta.SIN_CONEXION);
        }
        // Aunque un adaptador defectuoso devolviera false junto a un fallo tecnico, jamas se vuelve "No coincide".
        assertThat(ClaseRespuesta.de(new RespuestaEntidad(Boolean.FALSE, ResultadoTecnico.TIMEOUT, null, "x")))
                .isEqualTo(ClaseRespuesta.SIN_CONEXION);
        assertThat(ClaseRespuesta.de(null)).isEqualTo(ClaseRespuesta.SIN_CONEXION);
    }

    @Test
    void elContratoMinimoSoloTransmiteLosCamposDelRequisito() {
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("conyuge_documento_id", "8-100-200");
        datos.put("conyuge_nombre", " Ana ");
        datos.put("pasaporte_numero", "SECRETO-123");
        datos.put("direccion_panama", "Calle 50");
        Map<String, String> p = ContratoMinimo.parametros(List.of("conyuge_documento_id", "conyuge_nombre"), datos);
        assertThat(p).containsOnlyKeys("conyuge_documento_id", "conyuge_nombre");
        assertThat(p.get("conyuge_nombre")).isEqualTo("Ana");
        assertThat(p.values()).noneMatch(v -> v.contains("SECRETO"));
        assertThat(ContratoMinimo.faltantes(List.of("conyuge_documento_id", "fecha_matrimonio"), datos)).containsExactly("fecha_matrimonio");
        byte[] h1 = ContratoMinimo.hash("TE", "IDENTIDAD", p);
        datos.put("conyuge_nombre", "Ana Maria");
        assertThat(ContratoMinimo.hash("TE", "IDENTIDAD", ContratoMinimo.parametros(List.of("conyuge_documento_id", "conyuge_nombre"), datos)))
                .as("cambiar un parametro cambia la huella (D07)").isNotEqualTo(h1);
        datos.put("direccion_panama", "Otra calle");
        datos.put("conyuge_nombre", "Ana");
        assertThat(ContratoMinimo.hash("TE", "IDENTIDAD", ContratoMinimo.parametros(List.of("conyuge_documento_id", "conyuge_nombre"), datos)))
                .as("un dato que no se transmite no invalida").isEqualTo(h1);
    }

    @Test
    void losAdaptadoresSimuladosSonDeterministas() {
        assertThat(ReglasSimulacion.veredicto(List.of("DEMO-C-1", "Ana"))).isEqualTo(Veredicto.NO_COINCIDE);
        assertThat(ReglasSimulacion.veredicto(List.of("DEMO-C-2", "Ana"))).isEqualTo(Veredicto.COINCIDE);
        assertThat(ReglasSimulacion.veredicto(List.of("DEMO-C-10", "Ana"))).as("termina en 0: respuesta nula").isEqualTo(Veredicto.DESCONOCIDO);
        assertThat(ReglasSimulacion.veredicto(List.of("sin digitos"))).isEqualTo(Veredicto.DESCONOCIDO);
        assertThat(ReglasSimulacion.veredicto(List.of("8-100-201", "2025-03-12"))).as("decide el ultimo valor con digitos").isEqualTo(Veredicto.COINCIDE);
        assertThat(ReglasSimulacion.veredicto(List.of("x-timeout-2"))).isEqualTo(Veredicto.TIMEOUT);
        assertThat(ReglasSimulacion.veredicto(List.of("Lento"))).isEqualTo(Veredicto.LENTO);
        assertThat(ReglasSimulacion.veredicto(List.of("error de red"))).isEqualTo(Veredicto.ERROR_RED);
        assertThat(ReglasSimulacion.veredicto(List.of("sincontrato"))).isEqualTo(Veredicto.SIN_CONTRATO);
        assertThat(ReglasSimulacion.veredicto(List.of("limite"))).isEqualTo(Veredicto.LIMITE);
    }

    @Test
    void elAdaptadorSimuladoNoRegistraLosValoresTransmitidos() throws Exception {
        ch.qos.logback.classic.Logger log = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(
                pa.tramites.portal.integraciones.infra.AdaptadorSimulado.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> lista = new ch.qos.logback.core.read.ListAppender<>();
        lista.start();
        log.addAppender(lista);
        ch.qos.logback.classic.Level antes = log.getLevel();
        log.setLevel(ch.qos.logback.classic.Level.INFO);
        try {
            Map<String, String> parametros = new LinkedHashMap<>();
            parametros.put("conyuge_documento_id", "PASAPORTE-SECRETO-2");
            parametros.put("conyuge_nombre", "Persona Reservada");
            var respuesta = new pa.tramites.portal.integraciones.infra.AdaptadorSimulado("TE").consultar(
                    new pa.tramites.portal.integraciones.dominio.SolicitudConsulta("TE", "IDENTIDAD", parametros,
                            java.util.UUID.randomUUID(), 1000));
            assertThat(respuesta.coincide()).isTrue();
            assertThat(lista.list).isNotEmpty();
            assertThat(lista.list).noneMatch(e -> e.getFormattedMessage().contains("SECRETO")
                    || e.getFormattedMessage().contains("Reservada"));
        } finally {
            log.detachAppender(lista);
            log.setLevel(antes);
        }
    }
}
