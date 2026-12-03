package pa.tramites.portal.documentos;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.documentos.dominio.Veredicto;
import pa.tramites.portal.documentos.infra.AnalizadorHeuristico;
import pa.tramites.portal.testsupport.Archivos;

/** HU-059/070: el analizador heuristico rechaza EICAR y lanzadores, pone en cuarentena el contenido activo. */
@Tag("HU-070")
class AnalizadorHeuristicoTest {

    private final AnalizadorHeuristico analizador = new AnalizadorHeuristico();

    @Test
    void firmaEicarEsLaEstandar() {
        assertThat(Archivos.sha256Hex(AnalizadorHeuristico.firmaDePrueba()))
                .isEqualTo("275a021bbfb6489e54d471899f7db9d1663fc695ec2fe2a2c4538aabf651fd0f");
    }

    @Test
    void veredictos() {
        assertThat(analizador.analizar(Archivos.pdf(), "application/pdf").veredicto()).isEqualTo(Veredicto.LIMPIO);
        assertThat(analizador.analizar(Archivos.png(), "image/png").veredicto()).isEqualTo(Veredicto.LIMPIO);
        assertThat(analizador.analizar(Archivos.pdfConEicar(), "application/pdf").veredicto()).isEqualTo(Veredicto.MALICIOSO);
        assertThat(analizador.analizar(Archivos.pdfConLaunch(), "application/pdf").veredicto()).isEqualTo(Veredicto.MALICIOSO);
        assertThat(analizador.analizar(Archivos.ejecutable(), "application/pdf").veredicto()).isEqualTo(Veredicto.MALICIOSO);
        assertThat(analizador.analizar(Archivos.pdfConJavascript(), "application/pdf").veredicto())
                .isEqualTo(Veredicto.NO_CONCLUYENTE);
    }
}
