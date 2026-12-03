package pa.tramites.portal.poder.dominio;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Vistas del poder y de la autorizacion de consulta (POD-01..11). Asignar un responsable NO otorga poder (D03): el poder
 * es una representacion propia, revisada por un revisor independiente, y su vigencia se calcula por fecha.
 */
public final class PoderVistas {

    private PoderVistas() { }

    /** Decision sobre un poder (aprobacion, rechazo con motivo o revocacion). */
    public record Decision(UUID id, TipoDecision decision, UUID revisorId, String revisorNombre, String motivo,
                           OffsetDateTime creadoEn) { }

    /** Acciones que la sesion puede intentar sobre el poder (el servidor siempre vuelve a decidir). */
    public record AccionesPoder(boolean decidir, boolean revocar, boolean adjuntarDocumento) { }

    /**
     * Poder. {@code vigencia} se calcula por fecha (un poder APROBADA con {@code hasta} pasada es VENCIDO sin cambiar de
     * estado). {@code documentoId} solo lo ven quienes pueden descargar el soporte.
     */
    public record Poder(UUID id, UUID clienteId, String clienteNombre, UUID abogadoId, String abogadoNombre,
                        String alcance, List<String> facultades, LocalDate desde, LocalDate hasta,
                        EstadoRepresentacion estado, Vigencia vigencia, boolean tieneDocumento, UUID documentoId,
                        String referenciaDocumental, UUID registradaPorId, String registradaPorNombre,
                        OffsetDateTime registradaEn, OffsetDateTime revocadaEn, String motivoRevocacion, int revision,
                        List<Decision> decisiones, AccionesPoder acciones) { }

    /** Motivo por el que NO se puede actuar (codigo estable + mensaje). */
    public record Motivo(String codigo, String mensaje) { }

    /** Resultado de comprobar la condicion de actuar (D04) para un expediente y una fecha. */
    public record PuedeActuar(boolean puede, LocalDate fecha, String facultad, UUID poderId, List<Motivo> motivos) { }

    /** Aviso de privacidad (version, texto y huella SHA-256 en hexadecimal). */
    public record Aviso(UUID id, String version, String texto, String hashSha256, LocalDate vigenteDesde,
                        LocalDate vigenteHasta) { }

    /** Autorizacion de consulta: finalidad + base + version del aviso + IP; la casilla aislada no basta (HU-040, 041). */
    public record Autorizacion(UUID id, UUID clienteId, String finalidad, String baseAplicable, String avisoVersion,
                               String avisoHash, List<String> entidades, UUID registradaPorId,
                               String registradaPorNombre, OffsetDateTime registradaEn, String ipRegistro,
                               UUID evidenciaDocumentoId, LocalDate vigenteHasta, String estado,
                               OffsetDateTime revocadaEn, String motivoRevocacion) { }
}
