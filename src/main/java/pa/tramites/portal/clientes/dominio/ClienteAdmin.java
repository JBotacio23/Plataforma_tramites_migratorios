package pa.tramites.portal.clientes.dominio;

import java.util.UUID;

/**
 * Cartera del bufete para el administrador (CLI-14, HU-017): nombre, titular y numero de casos. NUNCA incluye
 * pasaporte, RUEX ni datos de contacto (el administrador no accede por rol, G-16).
 */
public record ClienteAdmin(
        UUID clienteId,
        String nombres,
        String apellidos,
        String nombreCompleto,
        ClienteEstado estado,
        UUID titularId,
        String titularNombre,
        long expedientes,
        long expedientesAbiertos,
        int revision) { }
