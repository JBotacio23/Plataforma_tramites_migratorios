package pa.tramites.portal.bufete.dominio;

import java.util.UUID;

/** Perfil de la organizacion (bufete contratante). */
public record Bufete(
        UUID id,
        String razonSocial,
        String contactoNombre,
        String contactoEmail,
        String contactoTelefono,
        String modo,
        int umbralAlertaDias,
        int plazoDerechosDiasHabiles,
        boolean activo,
        int revision,
        String tipoOrganizacion) { }
