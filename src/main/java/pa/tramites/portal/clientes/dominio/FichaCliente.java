package pa.tramites.portal.clientes.dominio;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import pa.tramites.portal.seguridad.NivelAcceso;

/**
 * Ficha del cliente (HU-007). {@code clienteId} (identificador interno) y {@code ruex} son campos SEPARADOS: el RUEX
 * es opcional y nunca se inventa. Con nivel de ficha minima (responsable, revisor, delegado de un caso) los datos
 * sensibles (pasaporte, RUEX, nacimiento, contacto) se omiten ({@code fichaCompleta=false}).
 */
public record FichaCliente(
        UUID clienteId,
        String nombres,
        String apellidos,
        String nombreCompleto,
        Short nacionalidadId,
        String nacionalidad,
        LocalDate fechaNacimiento,
        String pasaporte,
        String ruex,
        String telefono,
        String emailContacto,
        String direccionPa,
        UUID titularId,
        String titularNombre,
        ClienteEstado estado,
        OffsetDateTime archivadoEn,
        int revision,
        OffsetDateTime creadoEn,
        NivelAcceso nivel,
        boolean fichaCompleta,
        Permitidas acciones) {

    /** Acciones que la sesion actual puede intentar sobre la ficha (el servidor siempre vuelve a decidir). */
    public record Permitidas(boolean editar, boolean editarRuex, boolean archivar, boolean reactivar, boolean delegar,
                             boolean crearExpediente) { }

    /** Copia con el nivel y las acciones calculadas para la sesion. */
    public FichaCliente conNivel(NivelAcceso nuevoNivel, Permitidas permitidas) {
        return new FichaCliente(clienteId, nombres, apellidos, nombreCompleto, nacionalidadId, nacionalidad,
                fechaNacimiento, pasaporte, ruex, telefono, emailContacto, direccionPa, titularId, titularNombre,
                estado, archivadoEn, revision, creadoEn, nuevoNivel, nuevoNivel != null && nuevoNivel.fichaCompleta(),
                permitidas);
    }

    /** Ficha minima: sin pasaporte, RUEX, fecha de nacimiento ni datos de contacto. */
    public FichaCliente minimizada() {
        return new FichaCliente(clienteId, nombres, apellidos, nombreCompleto, nacionalidadId, nacionalidad, null,
                null, null, null, null, null, titularId, titularNombre, estado, archivadoEn, revision, creadoEn, nivel,
                false, acciones);
    }
}
