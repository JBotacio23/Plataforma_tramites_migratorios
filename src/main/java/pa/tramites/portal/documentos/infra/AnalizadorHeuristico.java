package pa.tramites.portal.documentos.infra;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pa.tramites.portal.documentos.app.AnalizadorArchivo;
import pa.tramites.portal.documentos.dominio.ResultadoAnalisis;
import pa.tramites.portal.documentos.dominio.Veredicto;

/**
 * Analizador por defecto (G-07): busca en el contenido la firma EICAR, cabeceras de ejecutables incrustados, codigo
 * incrustado en imagenes (polyglots), PDF con {@code /Launch} (malicioso) o con JavaScript / archivos incrustados
 * (no concluyente: queda en cuarentena) y datos anexos tras el fin de un PNG. NO sustituye a un antivirus: ClamAV es la
 * opcion para produccion. La firma EICAR se ensambla en ejecucion para que ni el codigo fuente ni el binario la
 * contengan como cadena completa.
 */
@Component
@ConditionalOnProperty(prefix = "app.documentos", name = "analizador", havingValue = "heuristico", matchIfMissing = true)
public class AnalizadorHeuristico implements AnalizadorArchivo {

    public static final String NOMBRE = "heuristico";

    private static final String EICAR = String.join("", "X5O!P%@AP[4\\PZX54(P^)7CC)7}$", "EICAR-STANDARD-",
            "ANTIVIRUS-TEST-FILE!", "$H+H*");
    private static final List<String> EJECUTABLE = List.of("This program cannot be run in DOS mode", "\u007fELF");
    private static final List<String> CODIGO_EN_IMAGEN = List.of("<?php", "<script", "<%@");
    private static final List<String> PDF_MALICIOSO = List.of("/Launch");
    private static final List<String> PDF_ACTIVO = List.of("/JavaScript", "/JS ", "/JS(", "/EmbeddedFile", "/RichMedia");
    private static final byte[] FIN_PNG = {'I', 'E', 'N', 'D'};
    private static final int HOLGURA_PNG = 16;
    private static final int LARGO_FIN_PNG = 8;

    /** Firma de prueba EICAR (inofensiva) para la semilla de demostracion y las pruebas; se ensambla en ejecucion. */
    public static byte[] firmaDePrueba() {
        return EICAR.getBytes(StandardCharsets.ISO_8859_1);
    }

    @Override
    public String nombre() {
        return NOMBRE;
    }

    @Override
    public ResultadoAnalisis analizar(byte[] contenido, String mime) {
        String texto = new String(contenido, StandardCharsets.ISO_8859_1);
        if (texto.contains(EICAR)) {
            return malicioso("Firma de prueba EICAR detectada");
        }
        if (EJECUTABLE.stream().anyMatch(texto::contains) || empiezaConEjecutable(contenido)) {
            return malicioso("Contenido ejecutable incrustado");
        }
        if ("application/pdf".equals(mime)) {
            return analizarPdf(texto);
        }
        if (CODIGO_EN_IMAGEN.stream().anyMatch(texto::contains)) {
            return malicioso("Código incrustado en una imagen");
        }
        if ("image/png".equals(mime) && datosTrasFinDePng(contenido)) {
            return new ResultadoAnalisis(Veredicto.NO_CONCLUYENTE, NOMBRE, "Datos anexos tras el fin de la imagen PNG");
        }
        return ResultadoAnalisis.limpio(NOMBRE);
    }

    private static ResultadoAnalisis analizarPdf(String texto) {
        if (PDF_MALICIOSO.stream().anyMatch(texto::contains)) {
            return malicioso("PDF con acción de lanzamiento de programas");
        }
        if (PDF_ACTIVO.stream().anyMatch(texto::contains)) {
            return new ResultadoAnalisis(Veredicto.NO_CONCLUYENTE, NOMBRE,
                    "PDF con contenido activo (JavaScript o archivos incrustados): requiere revisión");
        }
        return ResultadoAnalisis.limpio(NOMBRE);
    }

    private static ResultadoAnalisis malicioso(String motivo) {
        return new ResultadoAnalisis(Veredicto.MALICIOSO, NOMBRE, motivo);
    }

    private static boolean empiezaConEjecutable(byte[] c) {
        return c.length > 1 && ((c[0] == 'M' && c[1] == 'Z') || (c.length > 3 && c[0] == 0x7f && c[1] == 'E'
                && c[2] == 'L' && c[3] == 'F'));
    }

    /** True si tras el ultimo chunk IEND quedan mas de unos pocos bytes (CRC incluido). */
    private static boolean datosTrasFinDePng(byte[] c) {
        for (int i = c.length - LARGO_FIN_PNG; i >= 0; i--) {
            if (c[i] == FIN_PNG[0] && c[i + 1] == FIN_PNG[1] && c[i + 2] == FIN_PNG[2] && c[i + 3] == FIN_PNG[3]) {
                return c.length - (i + FIN_PNG.length + 4) > HOLGURA_PNG;
            }
        }
        return false;
    }
}
