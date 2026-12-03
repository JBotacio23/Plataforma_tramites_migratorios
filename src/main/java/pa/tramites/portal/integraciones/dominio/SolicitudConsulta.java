package pa.tramites.portal.integraciones.dominio;

import java.util.Map;
import java.util.UUID;

/**
 * Lo UNICO que se transmite a una entidad (HU-072, Ley 81): el tipo de verificacion y los campos minimos del contrato.
 * Nunca el expediente, el cliente ni otros datos. {@code correlacion} enlaza intentos y logs (HU-089).
 */
public record SolicitudConsulta(String entidad, String verificacionTipo, Map<String, String> parametros, UUID correlacion,
                                int timeoutMs) { }
