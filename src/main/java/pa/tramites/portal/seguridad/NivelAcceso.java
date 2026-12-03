package pa.tramites.portal.seguridad;

import java.util.Optional;

/**
 * Relacion del usuario de la sesion con un cliente o expediente (PLANIFICACION 5.2), calculada en SQL por
 * {@code portal.fn_nivel_cliente / fn_nivel_expediente}. El ADMINISTRADOR no tiene nivel por rol (G-16).
 */
public enum NivelAcceso {
    /** Abogado titular del cliente: ficha completa y todos sus expedientes. */
    TITULAR,
    /** Asistente con delegacion vigente de TODO el cliente: ficha completa y sus expedientes. */
    DELEGADO,
    /** Asistente con delegacion vigente de un caso concreto: ese expediente y ficha minima del cliente. */
    DELEGADO_EXPEDIENTE,
    /** Responsable de algun expediente del cliente: ese expediente y ficha minima del cliente. */
    RESPONSABLE,
    /** Revisor asignado a un expediente ya remitido: lectura y decision de ese caso, ficha minima. */
    REVISOR;

    /** True si el nivel permite ver la ficha completa del cliente (identidad, contacto, RUEX). */
    public boolean fichaCompleta() {
        return this == TITULAR || this == DELEGADO;
    }

    /** Convierte el texto devuelto por la funcion SQL (nulo = sin relacion). */
    public static Optional<NivelAcceso> deSql(String valor) {
        return valor == null ? Optional.empty() : Optional.of(valueOf(valor));
    }
}
