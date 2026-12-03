package pa.tramites.portal.revision.dominio;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import pa.tramites.portal.verificaciones.dominio.FilaComprobacion;

/**
 * Lista de bloqueos de la aprobacion (REV-05; HU-097, 068, 082, 086; D06, G-22). Funcion PURA: recibe el estado de los
 * requisitos y devuelve que impide aprobar y que solo se advierte. Una respuesta nula, negativa, sin conexion, caducada,
 * invalidada o desactualizada NUNCA habilita aprobar; un documento vencido o sin disponibilidad tampoco; una
 * comprobacion SIMULADA solo habilita en un bufete de DEMOSTRACION (y se rotula).
 */
public final class PreflightEvaluador {

    public static final String FALTANTE_DOCUMENTO = "FALTANTE_DOCUMENTO";
    public static final String DOCUMENTO_PENDIENTE = "DOCUMENTO_PENDIENTE";
    public static final String DOCUMENTO_OBSERVADO = "DOCUMENTO_OBSERVADO";
    public static final String DOCUMENTO_VENCIDO = "DOCUMENTO_VENCIDO";
    public static final String DOCUMENTO_NO_DISPONIBLE = "DOCUMENTO_NO_DISPONIBLE";
    public static final String VERIFICACION_SIN_COMPROBAR = "VERIFICACION_SIN_COMPROBAR";
    public static final String VERIFICACION_PENDIENTE = "VERIFICACION_PENDIENTE";
    public static final String VERIFICACION_NEGATIVA = "VERIFICACION_NEGATIVA";
    public static final String VERIFICACION_DESCONOCIDA = "VERIFICACION_DESCONOCIDA";
    public static final String VERIFICACION_SIN_CONEXION = "VERIFICACION_SIN_CONEXION";
    public static final String VERIFICACION_CADUCADA = "VERIFICACION_CADUCADA";
    public static final String VERIFICACION_INVALIDADA = "VERIFICACION_INVALIDADA";
    public static final String VERIFICACION_DESACTUALIZADA = "VERIFICACION_DESACTUALIZADA";
    public static final String VERIFICACION_SIMULADA_EN_PRODUCCION = "VERIFICACION_SIMULADA_EN_PRODUCCION";
    public static final String VERIFICACION_SIMULADA = "VERIFICACION_SIMULADA";
    public static final String VERIFICACION_MANUAL = "VERIFICACION_MANUAL";

    private static final String ANCLA = "requisito-";

    /** Un bloqueo (impide aprobar) o una advertencia (se informa al revisor). */
    public record Bloqueo(String codigo, UUID requisitoId, String requisito, String mensaje, String ancla) { }

    /** Requisito documental con su adjunto activo (si hay). {@code seguridad}: estado de seguridad del documento. */
    public record FilaDocumento(UUID requisitoId, String codigo, String nombre, boolean obligatorio, boolean aplica,
                                String adjuntoEstado, String seguridad, boolean exigeVigencia, LocalDate venceEfectivo) { }

    /** Resultado: bloqueos (no se aprueba) y advertencias (se aprueba, pero el revisor las ve). */
    public record Resultado(List<Bloqueo> bloqueos, List<Bloqueo> advertencias) { }

    private PreflightEvaluador() { }

    public static Resultado evaluar(List<FilaDocumento> documentos, List<FilaComprobacion> verificaciones,
                                    boolean bufeteDemostracion, LocalDate hoy) {
        List<Bloqueo> bloqueos = new ArrayList<>();
        List<Bloqueo> advertencias = new ArrayList<>();
        for (FilaDocumento d : documentos) {
            if (d.aplica()) {
                documento(d, hoy, bloqueos);
            }
        }
        for (FilaComprobacion v : verificaciones) {
            if (v.aplica()) {
                verificacion(v, bufeteDemostracion, hoy, bloqueos, advertencias);
            }
        }
        return new Resultado(List.copyOf(bloqueos), List.copyOf(advertencias));
    }

    private static void documento(FilaDocumento d, LocalDate hoy, List<Bloqueo> out) {
        if (d.adjuntoEstado() == null) {
            if (d.obligatorio()) {
                out.add(b(FALTANTE_DOCUMENTO, d.requisitoId(), d.nombre(), "Falta el documento obligatorio «" + d.nombre() + "»."));
            }
            return;
        }
        switch (d.adjuntoEstado()) {
            case "EN_REVISION" -> out.add(b(DOCUMENTO_PENDIENTE, d.requisitoId(), d.nombre(),
                    "El documento «" + d.nombre() + "» aún no fue aceptado por el revisor."));
            case "OBSERVADO" -> out.add(b(DOCUMENTO_OBSERVADO, d.requisitoId(), d.nombre(),
                    "El documento «" + d.nombre() + "» está observado."));
            case "VENCIDO" -> out.add(b(DOCUMENTO_VENCIDO, d.requisitoId(), d.nombre(),
                    "El documento «" + d.nombre() + "» está vencido."));
            default -> { }
        }
        if ("ACEPTADO".equals(d.adjuntoEstado()) && d.exigeVigencia() && d.venceEfectivo() != null
                && d.venceEfectivo().isBefore(hoy)) {
            out.add(b(DOCUMENTO_VENCIDO, d.requisitoId(), d.nombre(),
                    "El documento «" + d.nombre() + "» venció el " + d.venceEfectivo() + "."));
        }
        if (d.seguridad() != null && !"DISPONIBLE".equals(d.seguridad())) {
            out.add(b(DOCUMENTO_NO_DISPONIBLE, d.requisitoId(), d.nombre(),
                    "El documento «" + d.nombre() + "» no está disponible (cuarentena o rechazado)."));
        }
    }

    private static void verificacion(FilaComprobacion v, boolean demostracion, LocalDate hoy, List<Bloqueo> bloqueos,
                                     List<Bloqueo> advertencias) {
        if (v.estado() == null) {
            if (v.obligatorio()) {
                bloqueos.add(b(VERIFICACION_SIN_COMPROBAR, v.requisitoId(), v.nombre(),
                        "Falta comprobar «" + v.nombre() + "»."));
            }
            return;
        }
        switch (v.estado()) {
            case "PENDIENTE" -> bloqueos.add(b(VERIFICACION_PENDIENTE, v.requisitoId(), v.nombre(),
                    "La comprobación «" + v.nombre() + "» sigue pendiente."));
            case "NO_COINCIDE" -> bloqueos.add(b(VERIFICACION_NEGATIVA, v.requisitoId(), v.nombre(),
                    "La comprobación «" + v.nombre() + "» resultó «No coincide»."));
            case "DESCONOCIDO" -> bloqueos.add(b(VERIFICACION_DESCONOCIDA, v.requisitoId(), v.nombre(),
                    "La entidad no dio una respuesta concluyente para «" + v.nombre() + "» (Desconocido)."));
            case "SIN_CONEXION" -> bloqueos.add(b(VERIFICACION_SIN_CONEXION, v.requisitoId(), v.nombre(),
                    "No hubo conexión con la entidad para «" + v.nombre() + "»."));
            case "CADUCADA" -> bloqueos.add(b(VERIFICACION_CADUCADA, v.requisitoId(), v.nombre(),
                    "La comprobación «" + v.nombre() + "» caducó."));
            case "INVALIDADA" -> bloqueos.add(b(VERIFICACION_INVALIDADA, v.requisitoId(), v.nombre(),
                    "La comprobación «" + v.nombre() + "» se invalidó porque cambiaron los datos."));
            case "COINCIDE" -> coincide(v, demostracion, hoy, bloqueos, advertencias);
            default -> bloqueos.add(b(VERIFICACION_DESCONOCIDA, v.requisitoId(), v.nombre(),
                    "Estado de comprobación no reconocido para «" + v.nombre() + "»."));
        }
    }

    private static void coincide(FilaComprobacion v, boolean demostracion, LocalDate hoy, List<Bloqueo> bloqueos,
                                 List<Bloqueo> advertencias) {
        if (v.validaHasta() != null && v.validaHasta().isBefore(hoy)) {
            bloqueos.add(b(VERIFICACION_CADUCADA, v.requisitoId(), v.nombre(),
                    "La comprobación «" + v.nombre() + "» caducó el " + v.validaHasta() + "."));
            return;
        }
        if (v.desactualizada()) {
            bloqueos.add(b(VERIFICACION_DESACTUALIZADA, v.requisitoId(), v.nombre(),
                    "La comprobación «" + v.nombre() + "» no corresponde a los datos actuales."));
            return;
        }
        if ("SIMULADO".equals(v.origen())) {
            if (demostracion) {
                advertencias.add(b(VERIFICACION_SIMULADA, v.requisitoId(), v.nombre(),
                        "«" + v.nombre() + "» se comprobó con un adaptador SIMULADO (bufete de demostración)."));
            } else {
                bloqueos.add(b(VERIFICACION_SIMULADA_EN_PRODUCCION, v.requisitoId(), v.nombre(),
                        "«" + v.nombre() + "» solo tiene una comprobación SIMULADA: no habilita aprobar en un bufete de producción."));
            }
        } else if ("MANUAL".equals(v.origen())) {
            advertencias.add(b(VERIFICACION_MANUAL, v.requisitoId(), v.nombre(),
                    "«" + v.nombre() + "» es una comprobación MANUAL registrada por el abogado."));
        }
    }

    private static Bloqueo b(String codigo, UUID requisitoId, String requisito, String mensaje) {
        return new Bloqueo(codigo, requisitoId, requisito, mensaje, ANCLA + requisitoId);
    }
}
