package pa.tramites.portal.privacidad.app;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.privacidad.dominio.AccionRetencion;
import pa.tramites.portal.privacidad.dominio.EstadoIncidente;
import pa.tramites.portal.privacidad.dominio.EstadoSolicitud;
import pa.tramites.portal.privacidad.dominio.Impacto;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Incidente;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Politica;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Solicitud;
import pa.tramites.portal.privacidad.dominio.TipoDato;
import pa.tramites.portal.privacidad.dominio.TipoSolicitud;

/** Persistencia de incidentes, solicitudes de derechos y retencion (V20). Toda consulta va filtrada por bufete + RLS. */
public interface PrivacidadRepositorio {

    // ===== HU-128 incidentes =====

    record NuevoIncidente(String titulo, String descripcion, Impacto impacto, String medidas, UUID responsableId,
                          OffsetDateTime detectadoEn) { }

    record CambioIncidente(EstadoIncidente estado, Impacto impacto, String medidas, UUID responsableId,
                           OffsetDateTime contenidoEn, OffsetDateTime cerradoEn) { }

    UUID insertarIncidente(UUID bufeteId, UUID registradoPor, NuevoIncidente n);

    List<Incidente> incidentes(UUID bufeteId, EstadoIncidente estado);

    Optional<Incidente> incidente(UUID bufeteId, UUID incidenteId);

    /** Devuelve las filas actualizadas (0 = revision vencida). */
    int actualizarIncidente(UUID bufeteId, UUID incidenteId, CambioIncidente c, int revision);

    boolean esMiembroActivo(UUID bufeteId, UUID usuarioId);

    // ===== HU-126 solicitudes de derechos =====

    record NuevaSolicitud(UUID clienteId, TipoSolicitud tipo, String solicitante, String legitimacion,
                          boolean legitimacionVerificada, LocalDate recibidaEn, LocalDate venceEn) { }

    UUID insertarSolicitud(UUID bufeteId, UUID registradaPor, NuevaSolicitud n);

    List<Solicitud> solicitudes(UUID bufeteId, EstadoSolicitud estado, LocalDate hoy);

    Optional<Solicitud> solicitud(UUID bufeteId, UUID solicitudId, LocalDate hoy);

    int responderSolicitud(UUID bufeteId, UUID solicitudId, EstadoSolicitud estado, String respuesta,
                           boolean legitimacionVerificada, UUID respondidaPor, int revision);

    int marcarEnTramite(UUID bufeteId, UUID solicitudId, int revision);

    boolean existeCliente(UUID bufeteId, UUID clienteId);

    /** Plazo de respuesta configurado por el bufete (P17), en dias habiles; nulo si no hay. */
    Integer plazoDerechos(UUID bufeteId);

    // ===== HU-125 retencion =====

    List<Politica> politicas(UUID bufeteId);

    /** Inserta o actualiza la politica del tipo; {@code revision} nula = alta. Devuelve filas afectadas. */
    int guardarPolitica(UUID bufeteId, TipoDato tipo, AccionRetencion accion, Integer plazoMeses, String baseLegal,
                        boolean aValidar, UUID usuarioId, Integer revision);

    /** Registros que la politica alcanzaria hoy (solo conteo, nunca contenido). */
    long candidatos(UUID bufeteId, TipoDato tipo, int plazoMeses);

    /** Borra avisos leidos mas antiguos que el plazo (unica ejecucion real permitida desde el portal). */
    int borrarNotificacionesLeidas(UUID bufeteId, int plazoMeses);

    record Ejecucion(UUID id, OffsetDateTime ejecutadaEn) { }

    Ejecucion registrarEjecucion(UUID bufeteId, boolean simulacro, String resumenJson, UUID usuarioId);
}
