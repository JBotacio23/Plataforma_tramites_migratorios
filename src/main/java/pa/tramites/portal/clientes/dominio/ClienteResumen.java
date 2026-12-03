package pa.tramites.portal.clientes.dominio;

import java.util.UUID;
import pa.tramites.portal.seguridad.NivelAcceso;

/** Fila de la cartera autorizada (CLI-02). El RUEX solo aparece con nivel de ficha completa. */
public record ClienteResumen(
        UUID clienteId,
        String nombres,
        String apellidos,
        String nombreCompleto,
        String nacionalidad,
        String ruex,
        ClienteEstado estado,
        UUID titularId,
        String titularNombre,
        NivelAcceso nivel,
        int revision) { }
