package pa.tramites.portal.documentos.infra;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pa.tramites.portal.config.AppProperties;
import pa.tramites.portal.documentos.app.AnalizadorArchivo;
import pa.tramites.portal.documentos.dominio.ResultadoAnalisis;
import pa.tramites.portal.documentos.dominio.Veredicto;

/**
 * Analizador opcional con ClamAV (perfil Compose {@code av}, {@code ANALIZADOR=clamav}) por el protocolo INSTREAM
 * (G-07). Primero aplica la heuristica local; si ClamAV no responde, el veredicto es NO_CONCLUYENTE (el archivo queda
 * en cuarentena): jamas se libera un archivo sin analizar.
 */
@Component
@ConditionalOnProperty(prefix = "app.documentos", name = "analizador", havingValue = "clamav")
public class AnalizadorClamAv implements AnalizadorArchivo {

    public static final String NOMBRE = "clamav";

    private static final Logger LOG = LoggerFactory.getLogger(AnalizadorClamAv.class);
    private static final int CONEXION_MS = 3000;
    private static final int LECTURA_MS = 30000;
    private static final int TROZO = 8192;

    private final String host;
    private final int puerto;
    private final AnalizadorHeuristico local = new AnalizadorHeuristico();

    public AnalizadorClamAv(AppProperties props) {
        this.host = props.documentos().clamavHost();
        this.puerto = props.documentos().clamavPuerto();
    }

    @Override
    public String nombre() {
        return NOMBRE;
    }

    @Override
    public ResultadoAnalisis analizar(byte[] contenido, String mime) {
        ResultadoAnalisis previo = local.analizar(contenido, mime);
        if (previo.veredicto() == Veredicto.MALICIOSO) {
            return previo;
        }
        try {
            return interpretar(consultar(contenido));
        } catch (IOException e) {
            LOG.warn("ClamAV no disponible en {}:{} ({}); el archivo queda en cuarentena", host, puerto,
                    e.getClass().getSimpleName());
            return new ResultadoAnalisis(Veredicto.NO_CONCLUYENTE, NOMBRE, "El analizador ClamAV no respondió");
        }
    }

    private String consultar(byte[] contenido) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, puerto), CONEXION_MS);
            socket.setSoTimeout(LECTURA_MS);
            OutputStream salida = socket.getOutputStream();
            DataOutputStream datos = new DataOutputStream(salida);
            salida.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            for (int pos = 0; pos < contenido.length; pos += TROZO) {
                int largo = Math.min(TROZO, contenido.length - pos);
                datos.writeInt(largo);
                datos.write(contenido, pos, largo);
            }
            datos.writeInt(0);
            datos.flush();
            return leerRespuesta(socket.getInputStream());
        }
    }

    private static String leerRespuesta(InputStream entrada) throws IOException {
        ByteArrayOutputStream acumulado = new ByteArrayOutputStream();
        int b = entrada.read();
        while (b > 0) {
            acumulado.write(b);
            b = entrada.read();
        }
        return acumulado.toString(StandardCharsets.US_ASCII).trim();
    }

    /** Interpreta la respuesta de clamd: {@code stream: OK}, {@code stream: <firma> FOUND} o un error. */
    static ResultadoAnalisis interpretar(String respuesta) {
        if (respuesta.endsWith("OK")) {
            return ResultadoAnalisis.limpio(NOMBRE);
        }
        if (respuesta.endsWith("FOUND")) {
            String firma = respuesta.replaceFirst("^stream:\\s*", "").replaceFirst("\\s*FOUND$", "");
            return new ResultadoAnalisis(Veredicto.MALICIOSO, NOMBRE, "Detectado por ClamAV: " + firma);
        }
        return new ResultadoAnalisis(Veredicto.NO_CONCLUYENTE, NOMBRE, "Respuesta de ClamAV no concluyente");
    }
}
