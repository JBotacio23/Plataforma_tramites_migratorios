package pa.tramites.portal.seguimiento.dominio;

import java.util.Arrays;
import java.util.List;
import pa.tramites.portal.expedientes.dominio.Seguimiento;

/**
 * Maquina de estados del seguimiento externo (plan 4.5; HU-101..107, 109). Funcion pura que replica la que impone el
 * trigger de BD. CITA y NOTIFICACION no cambian el estado y se admiten entre PRESENTADO y RESUELTO_*; no existe un
 * estado "Rechazado" ni se llega a EN_TRAMITE sin haber presentado.
 */
public final class ReglasSeguimiento {

    private ReglasSeguimiento() { }

    /** Tipos admitidos con el seguimiento actual. */
    public static List<TipoActuacion> siguientes(Seguimiento actual) {
        return Arrays.stream(TipoActuacion.values()).filter(t -> permite(actual, t)).toList();
    }

    public static boolean permite(Seguimiento actual, TipoActuacion tipo) {
        return switch (actual) {
            case NO_PRESENTADO -> tipo == TipoActuacion.PRESENTACION;
            case PRESENTADO -> tipo != TipoActuacion.PRESENTACION && tipo != TipoActuacion.CIERRE;
            case EN_TRAMITE -> tipo != TipoActuacion.PRESENTACION && tipo != TipoActuacion.CIERRE
                    && tipo != TipoActuacion.EN_TRAMITE;
            case RESUELTO_FAVORABLE, RESUELTO_DESFAVORABLE ->
                tipo == TipoActuacion.CITA || tipo == TipoActuacion.NOTIFICACION || tipo == TipoActuacion.CIERRE;
            case CERRADO -> false;
        };
    }

    /** Seguimiento resultante de registrar el tipo (CITA y NOTIFICACION lo conservan). */
    public static Seguimiento resultante(Seguimiento actual, TipoActuacion tipo) {
        return switch (tipo) {
            case PRESENTACION -> Seguimiento.PRESENTADO;
            case EN_TRAMITE -> Seguimiento.EN_TRAMITE;
            case RESOLUCION_FAVORABLE -> Seguimiento.RESUELTO_FAVORABLE;
            case RESOLUCION_DESFAVORABLE -> Seguimiento.RESUELTO_DESFAVORABLE;
            case CIERRE -> Seguimiento.CERRADO;
            case CITA, NOTIFICACION -> actual;
        };
    }

    /** Codigo de error estable cuando el tipo no se admite; {@code null} si se admite. */
    public static String codigoRechazo(Seguimiento actual, TipoActuacion tipo) {
        if (permite(actual, tipo)) {
            return null;
        }
        if (actual == Seguimiento.CERRADO) {
            return "EXPEDIENTE_CERRADO";
        }
        if (actual == Seguimiento.NO_PRESENTADO) {
            return "SIN_PRESENTACION";
        }
        if (tipo == TipoActuacion.PRESENTACION) {
            return "YA_PRESENTADO";
        }
        if (tipo == TipoActuacion.CIERRE) {
            return "CIERRE_SIN_RESOLUCION";
        }
        return "TRANSICION_INVALIDA";
    }

    /** Mensaje para el usuario del rechazo. */
    public static String mensajeRechazo(Seguimiento actual, TipoActuacion tipo) {
        return switch (codigoRechazo(actual, tipo) == null ? "" : codigoRechazo(actual, tipo)) {
            case "EXPEDIENTE_CERRADO" -> "El seguimiento está cerrado; no admite más actuaciones.";
            case "SIN_PRESENTACION" -> "Primero registre la presentación: el caso aún no fue presentado (no se salta del borrador).";
            case "YA_PRESENTADO" -> "El caso ya tiene una presentación registrada.";
            case "CIERRE_SIN_RESOLUCION" -> "Solo se cierra el seguimiento después de registrar una resolución.";
            default -> "La actuación «" + tipo.etiqueta() + "» no es válida con el seguimiento actual (" + actual + ").";
        };
    }
}
