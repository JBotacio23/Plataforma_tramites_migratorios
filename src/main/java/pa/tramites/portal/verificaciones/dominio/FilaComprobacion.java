package pa.tramites.portal.verificaciones.dominio;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Requisito de verificacion con su comprobacion vigente, tal como la necesita la aprobacion (preflight). Estado nulo =
 * nunca comprobado; {@code desactualizada}: los parametros transmitidos ya no coinciden con los datos actuales.
 */
public record FilaComprobacion(UUID requisitoId, String codigo, String nombre, boolean obligatorio, boolean aplica,
                               String estado, String origen, LocalDate validaHasta, boolean desactualizada) { }
