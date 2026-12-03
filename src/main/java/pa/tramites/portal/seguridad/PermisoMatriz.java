package pa.tramites.portal.seguridad;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * UNICA fuente de la matriz rol x operacion (PLANIFICACION 5.3, HU-113). La prueba MatrizDocumentadaVsCodigoTest la
 * compara con {@code docs/seguridad/matriz-permisos.md}. Orden de columnas: ADMINISTRADOR, ABOGADO, ASISTENTE,
 * REVISOR, AUDITOR, PROVEEDOR.
 */
public final class PermisoMatriz {

    /** Orden de roles de las columnas de la matriz. */
    public static final Rol[] ROLES = {Rol.ADMINISTRADOR, Rol.ABOGADO, Rol.ASISTENTE, Rol.REVISOR, Rol.AUDITOR,
        Rol.PROVEEDOR};

    private static final String SOLO_ABOGADO = "N P N N N N";
    private static final Map<Permiso, Map<Rol, Nivel>> MATRIZ = new EnumMap<>(Permiso.class);

    static {
        fila(Permiso.CONSULTAR_CARTERA, "A P C C A N");
        fila(Permiso.PREPARAR_BORRADOR, "C P C R N N");
        fila(Permiso.ASIGNAR_TITULAR_RESPONSABLE, "P C N N N N");
        fila(Permiso.REGISTRAR_PODER, "C P C R N N");
        fila(Permiso.REVISAR_APROBAR, "C C N P N N");
        fila(Permiso.REGISTRAR_ACTUACION, "C P N R N N");
        fila(Permiso.CREAR_CORREGIR_CLIENTE, "N P C N N N");
        fila(Permiso.DELEGAR, SOLO_ABOGADO);
        fila(Permiso.ADJUNTAR_DOCUMENTOS, "C P P N N N");
        fila(Permiso.DESCARGAR_ADJUNTO, "C P C C N N");
        fila(Permiso.EJECUTAR_COMPROBACION, SOLO_ABOGADO);
        fila(Permiso.REMITIR_REVISION, "N C N N N N");
        fila(Permiso.GESTIONAR_EQUIPO, "P N N N N C");
        fila(Permiso.CONSULTAR_AUDITORIA, "P N N N P C");
        fila(Permiso.REPORTES, "P N N N A N");
        fila(Permiso.LICENCIA, "P N N N N P");
        fila(Permiso.PRIVACIDAD, "P N N N A N");
        fila(Permiso.PUBLICAR_CATALOGO, "N N N N N P");
        fila(Permiso.SOPORTE_EXCEPCIONAL, "P N N N N C");
        fila(Permiso.CREAR_EXPEDIENTE, SOLO_ABOGADO);
    }

    private PermisoMatriz() { }

    private static void fila(Permiso permiso, String niveles) {
        String[] celdas = niveles.split(" ");
        Map<Rol, Nivel> porRol = new EnumMap<>(Rol.class);
        for (int i = 0; i < ROLES.length; i++) {
            porRol.put(ROLES[i], Nivel.valueOf(celdas[i]));
        }
        MATRIZ.put(permiso, porRol);
    }

    public static Nivel nivel(Rol rol, Permiso permiso) {
        return MATRIZ.get(permiso).get(rol);
    }

    /** Mejor nivel que otorga el conjunto de roles (orden P, C, A, R, N). */
    public static Nivel mejor(Set<Rol> roles, Permiso permiso) {
        Nivel mejor = Nivel.N;
        for (Rol rol : roles) {
            Nivel n = nivel(rol, permiso);
            if (n.ordinal() < mejor.ordinal()) {
                mejor = n;
            }
        }
        return mejor;
    }

    /** True si algun rol del conjunto tiene la capacidad (P, C o A) para la operacion. */
    public static boolean puede(Set<Rol> roles, Permiso permiso) {
        for (Rol rol : roles) {
            if (nivel(rol, permiso).concedeCapacidad()) {
                return true;
            }
        }
        return false;
    }
}
