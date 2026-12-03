package pa.tramites.portal.documentos.app;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/**
 * Almacen del CONTENIDO de los documentos. La implementacion actual guarda BYTEA en {@code documento_blob} (tabla aparte);
 * la interfaz permite cambiar a otro almacen sin tocar el dominio (RK-11: decidir antes de cambiarlo). Exige una
 * transaccion con contexto de bufete (RLS). Nunca se sirve contenido que no este DISPONIBLE: lo decide el servicio.
 */
public interface AlmacenDocumental {

    /** Guarda el contenido del documento (una sola vez; el contenido no se reescribe). */
    void guardar(UUID bufeteId, UUID documentoId, InputStream contenido, long longitud);

    /** Copia el contenido a {@code destino}; devuelve false si no existe. */
    boolean leer(UUID bufeteId, UUID documentoId, OutputStream destino);

    /** Elimina el contenido (solo documentos rechazados: lo impone un trigger); devuelve cuantos borro. */
    int eliminar(UUID bufeteId, UUID documentoId);
}
