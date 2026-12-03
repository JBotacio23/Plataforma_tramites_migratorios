package pa.tramites.portal.equipo.dominio;

import java.util.Set;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.seguridad.Rol;

/**
 * Reglas de combinacion de roles (G-20, HU-160). Se aplican en el servidor y, como defensa en profundidad, en la BD
 * (triggers diferidos de {@code miembro_rol}).
 */
public final class ReglasRoles {
    private static final String COD_ROLES = "ROLES_INVALIDOS";


    private ReglasRoles() { }

    /** Valida el conjunto de roles de un miembro; lanza 422 {@code ROLES_INVALIDOS} si no es coherente. */
    public static void validar(Set<Rol> roles) {
        if (roles == null || roles.isEmpty()) {
            throw ApiException.invalido(COD_ROLES, "Indique al menos un rol.");
        }
        if (roles.contains(Rol.PROVEEDOR)) {
            throw ApiException.invalido(COD_ROLES, "El rol Proveedor no se asigna a integrantes del bufete.");
        }
        if ((roles.contains(Rol.ASISTENTE) || roles.contains(Rol.AUDITOR)) && roles.size() > 1) {
            throw ApiException.invalido(COD_ROLES,
                    "Asistente y Auditor son roles exclusivos: no se combinan con otros.");
        }
        if (roles.contains(Rol.REVISOR) && !roles.contains(Rol.ABOGADO)) {
            throw ApiException.invalido(COD_ROLES, "El rol Revisor exige también el rol Abogado.");
        }
    }
}
