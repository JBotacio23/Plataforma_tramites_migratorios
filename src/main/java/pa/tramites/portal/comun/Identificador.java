package pa.tramites.portal.comun;

import java.util.UUID;

/**
 * Conversion de identificadores recibidos como texto. Un identificador mal formado (p. ej. un RUEX en lugar de un UUID)
 * se responde igual que uno inexistente o ajeno: 404 uniforme, sin pistas (HU-062, caso de seguridad 2).
 */
public final class Identificador {

    private Identificador() { }

    /** UUID del texto o 404 uniforme si no es un UUID valido. */
    public static UUID uuidONoEncontrado(String texto) {
        if (texto == null || texto.length() != 36) {
            throw ApiException.noEncontrado();
        }
        try {
            return UUID.fromString(texto);
        } catch (IllegalArgumentException e) {
            throw ApiException.noEncontrado();
        }
    }
}
