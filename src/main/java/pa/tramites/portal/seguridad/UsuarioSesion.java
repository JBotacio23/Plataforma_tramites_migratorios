package pa.tramites.portal.seguridad;

import java.io.Serializable;
import java.security.Principal;
import java.util.Set;
import java.util.UUID;

/**
 * Identidad autenticada guardada en la sesion (Spring Session JDBC). Solo contiene identificadores y roles; nunca
 * contrasenas ni datos de negocio. {@code bufeteId} es nulo para el proveedor.
 */
public record UsuarioSesion(UUID usuarioId, UUID bufeteId, boolean proveedor, String email, String nombre,
                            Set<Rol> roles) implements Principal, Serializable {

    private static final long serialVersionUID = 1L;

    public UsuarioSesion {
        roles = Set.copyOf(roles);
    }

    @Override
    public String getName() {
        return usuarioId.toString();
    }

    public boolean tieneRol(Rol rol) {
        return roles.contains(rol);
    }

    /** Valor de {@code app.rol} para el contexto transaccional. */
    public String rolContexto() {
        return proveedor ? Rol.PROVEEDOR.name() : "MIEMBRO";
    }
}
