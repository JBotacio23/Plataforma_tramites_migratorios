package pa.tramites.portal.seguridad;

import org.springframework.stereotype.Component;

/**
 * Bean {@code @perm} para {@code @PreAuthorize}. {@code puede}: el rol tiene la capacidad (P, C o A; la condicion fina
 * la resuelve AutorizacionRecurso). {@code pleno}: algun rol la tiene en nivel P (sin condicion), p. ej. administrar
 * el equipo; el proveedor solo tiene nivel C (restablecer 2FA, F9).
 */
@Component("perm")
public class PermisosSpel {

    private final AutorizacionRecurso autorizacion;

    public PermisosSpel(AutorizacionRecurso autorizacion) {
        this.autorizacion = autorizacion;
    }

    public boolean puede(String permiso) {
        return autorizacion.puede(Permiso.valueOf(permiso));
    }

    public boolean pleno(String permiso) {
        return autorizacion.nivel(Permiso.valueOf(permiso)) == Nivel.P;
    }
}
