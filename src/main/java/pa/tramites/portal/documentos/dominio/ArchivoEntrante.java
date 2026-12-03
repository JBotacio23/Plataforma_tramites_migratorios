package pa.tramites.portal.documentos.dominio;

import java.util.Arrays;

/**
 * Archivo recibido tal cual llega del cliente (multipart): nombre declarado, tipo declarado (NO se confia en el) y
 * contenido. El contenido es inmutable para el llamador: se entrega una copia defensiva.
 */
public final class ArchivoEntrante {

    private final String nombre;
    private final String mimeDeclarado;
    private final byte[] contenido;

    public ArchivoEntrante(String nombre, String mimeDeclarado, byte[] contenido) {
        this.nombre = nombre;
        this.mimeDeclarado = mimeDeclarado;
        this.contenido = contenido == null ? new byte[0] : Arrays.copyOf(contenido, contenido.length);
    }

    public String nombre() {
        return nombre;
    }

    public String mimeDeclarado() {
        return mimeDeclarado;
    }

    public byte[] contenido() {
        return Arrays.copyOf(contenido, contenido.length);
    }

    public int tamano() {
        return contenido.length;
    }
}
