package pa.tramites.portal.verificaciones;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.integraciones.app.RegistroFicticioRepositorio;
import pa.tramites.portal.integraciones.dominio.ComparadorRegistro;
import pa.tramites.portal.integraciones.dominio.ReglasSimulacion.Veredicto;
import pa.tramites.portal.integraciones.dominio.RespuestaEntidad;
import pa.tramites.portal.integraciones.dominio.ResultadoTecnico;
import pa.tramites.portal.integraciones.dominio.SolicitudConsulta;
import pa.tramites.portal.integraciones.infra.AdaptadorSimulado;

/** Sprint 6 (sin BD): comparacion contra el registro ficticio; null nunca se vuelve "No coincide" (D06). */
@Tag("HU-072")
class RegistroFicticioReglasTest {

    /** Registro en memoria con una sola persona: clave 88881001 = "Cónyuge De Prueba". */
    private static final RegistroFicticioRepositorio REGISTRO = (entidad, tipo, clave) ->
            "TE".equals(entidad) && "IDENTIDAD".equals(tipo) && "88881001".equals(clave)
                    ? Optional.of(List.of("Cónyuge De Prueba")) : Optional.empty();

    private static RespuestaEntidad consultar(String documento, String nombre) throws InterruptedException {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("conyuge_documento_id", documento);
        p.put("conyuge_nombre", nombre);
        return new AdaptadorSimulado("TE", REGISTRO).consultar(
                new SolicitudConsulta("TE", "IDENTIDAD", p, UUID.randomUUID(), 1000));
    }

    @Test
    void comparaCampoACampoSinTildesNiMayusculasNiEspaciosDeMas() {
        assertThat(ComparadorRegistro.comparar(List.of("Cónyuge De Prueba"), List.of("Cónyuge De Prueba")))
                .isEqualTo(Veredicto.COINCIDE);
        assertThat(ComparadorRegistro.comparar(List.of("  conyuge   de PRUEBA "), List.of("Cónyuge De Prueba")))
                .isEqualTo(Veredicto.COINCIDE);
        assertThat(ComparadorRegistro.comparar(List.of("Otra Persona"), List.of("Cónyuge De Prueba")))
                .isEqualTo(Veredicto.NO_COINCIDE);
        assertThat(ComparadorRegistro.comparar(List.of(), List.of("Cónyuge De Prueba")))
                .as("sin campos comparables: Desconocido, no No coincide").isEqualTo(Veredicto.DESCONOCIDO);
        assertThat(ComparadorRegistro.clave(" 8-888-1001 ")).isEqualTo("88881001");
    }

    @Test
    void elRegistroGuardadoMandaSobreLaReglaPorDigito() throws InterruptedException {
        // Por digito "8-888-1001" seria No coincide (impar); el registro dice que coincide.
        RespuestaEntidad ok = consultar("8-888-1001", "Cónyuge De Prueba");
        assertThat(ok.coincide()).isTrue();
        assertThat(ok.referencia()).startsWith("SIM-TE-REG-");
        // Cambiar el nombre y volver a consultar: No coincide.
        assertThat(consultar("8-888-1001", "Otra Persona").coincide()).isFalse();
    }

    @Test
    void sinRegistroSigueLaReglaPorDigitoYLasFallasSimuladasMandanSiempre() throws InterruptedException {
        assertThat(consultar("DEMO-C-2", "Ana").coincide()).as("clave no registrada: regla por digito").isTrue();
        assertThat(consultar("8-888-9990", "Ana").coincide()).as("termina en 0: Desconocido").isNull();
        RespuestaEntidad caida = consultar("8-888-1001", "Cónyuge ERROR De Prueba");
        assertThat(caida.coincide()).isNull();
        assertThat(caida.tecnico()).isEqualTo(ResultadoTecnico.ERROR_RED);
    }
}
