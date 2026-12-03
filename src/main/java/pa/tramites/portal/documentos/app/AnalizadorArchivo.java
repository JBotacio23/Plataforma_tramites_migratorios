package pa.tramites.portal.documentos.app;

import pa.tramites.portal.documentos.dominio.ResultadoAnalisis;

/**
 * Analizador de archivos recibidos (G-07). La implementacion por defecto es heuristica (firmas, contenido activo en PDF,
 * ejecutables, EICAR); ClamAV es opcional (perfil Compose {@code av}). Un fallo del analizador NUNCA libera el archivo:
 * produce {@code NO_CONCLUYENTE} y el documento queda en cuarentena.
 */
public interface AnalizadorArchivo {

    String nombre();

    ResultadoAnalisis analizar(byte[] contenido, String mime);
}
