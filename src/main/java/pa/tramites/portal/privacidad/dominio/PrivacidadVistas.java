package pa.tramites.portal.privacidad.dominio;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Vistas de salida del modulo de privacidad e incidentes (PRI-01..09). Nunca exponen contenido personal de clientes. */
public final class PrivacidadVistas {

    private PrivacidadVistas() { }

    /** Persona del bufete (responsable, registrador). */
    public record Persona(UUID id, String nombre) { }

    /** HU-128: incidente de seguridad. */
    public record Incidente(UUID id, String titulo, String descripcion, Impacto impacto, String medidas,
                            Persona responsable, OffsetDateTime detectadoEn, OffsetDateTime contenidoEn,
                            OffsetDateTime cerradoEn, EstadoIncidente estado, Persona registradoPor,
                            OffsetDateTime registradoEn, int revision) { }

    /** HU-126: solicitud de derechos con su plazo. {@code diasRestantes} negativo = vencida. */
    public record Solicitud(UUID id, UUID clienteId, String clienteNombre, TipoSolicitud tipo, String solicitante,
                            String legitimacion, boolean legitimacionVerificada, LocalDate recibidaEn, LocalDate venceEn,
                            long diasRestantes, boolean vencida, EstadoSolicitud estado, String respuesta,
                            OffsetDateTime respondidaEn, Persona respondidaPor, Persona registradaPor, int revision) { }

    /** HU-125: politica de un tipo de dato. {@code definida=false} cuando el bufete aun no la ha configurado. */
    public record Politica(TipoDato tipoDato, boolean definida, AccionRetencion accion, Integer plazoMeses,
                           String baseLegal, boolean aValidar, Persona actualizadaPor, OffsetDateTime actualizadaEn,
                           int revision) { }

    /** HU-125: politica completa del bufete (un renglon por tipo de dato) y aviso legal. */
    public record PoliticaRetencion(List<Politica> politicas, String aviso) { }

    /** HU-125: resultado de un simulacro o ejecucion: solo conteos por tipo de dato. */
    public record ResultadoRetencion(UUID ejecucionId, boolean simulacro, Map<String, Object> resumen,
                                     OffsetDateTime ejecutadaEn) { }
}
