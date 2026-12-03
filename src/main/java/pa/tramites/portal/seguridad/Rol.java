package pa.tramites.portal.seguridad;

import java.util.EnumSet;
import java.util.Set;

/**
 * Roles de la plataforma. Cinco son roles de miembro del bufete (columna {@code miembro_rol.rol}); PROVEEDOR es la
 * cuenta del proveedor del servicio (tabla propia, sin bufete). No existe un rol "socio" (HU-113).
 */
public enum Rol {
    ADMINISTRADOR("Administrador del bufete"),
    ABOGADO("Abogado"),
    ASISTENTE("Asistente"),
    REVISOR("Revisor"),
    AUDITOR("Auditor"),
    PROVEEDOR("Proveedor");

    private final String etiqueta;

    Rol(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String etiqueta() {
        return etiqueta;
    }

    /** Roles que un miembro del bufete puede tener (los que admite el CHECK de {@code miembro_rol}). */
    public static Set<Rol> deMiembro() {
        return EnumSet.complementOf(EnumSet.of(PROVEEDOR));
    }
}
