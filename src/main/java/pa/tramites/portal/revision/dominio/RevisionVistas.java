package pa.tramites.portal.revision.dominio;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import pa.tramites.portal.documentos.dominio.EstadoAdjunto;
import pa.tramites.portal.expedientes.dominio.EstadoRequisito;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Persona;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.revision.dominio.PreflightEvaluador.Bloqueo;

/** Vistas de la revision independiente y la subsanacion. Ninguna incluye contenido de archivos ni datos del formulario. */
public final class RevisionVistas {

    private RevisionVistas() { }

    /** Caso en la bandeja del revisor (REV-02). */
    public record BandejaItem(UUID expedienteId, String codigo, UUID clienteId, String clienteNombre, String modalidadCodigo,
                              String modalidadNombre, UUID versionId, int versionNumero, boolean esSubsanacion,
                              OffsetDateTime remitidaEn, Persona responsable, int documentosPendientes, int documentosTotal,
                              LocalDate venceEn, boolean vencido, int revision) { }

    /** Resultado de remitir (REV-01): contenido congelado y avisos. No se comunica nada al SNM. */
    public record Remision(UUID expedienteId, String codigo, UUID versionId, int versionNumero, EstadoVersion estado,
                           String contenidoHash, OffsetDateTime remitidaEn, Persona revisor, Fase fase, int revision,
                           List<Bloqueo> advertencias) { }

    /** Decision sobre un documento (REV-03/04). */
    public record DecisionDocumento(UUID decisionId, TipoDecisionRevision tipo, UUID adjuntoId, UUID requisitoId,
                                    String requisitoCodigo, EstadoAdjunto estadoAdjunto, EstadoRequisito estadoRequisito,
                                    String motivo, OffsetDateTime creadoEn) { }

    /** Quien puede decidir y por que (D05) para el usuario de la sesion. */
    public record Independencia(boolean cumple, boolean esRevisorAsignado, boolean esResponsable, boolean esPreparador,
                                String motivo) { }

    /** REV-05: bloqueos y advertencias de aprobacion. */
    public record Preflight(UUID expedienteId, UUID versionId, int versionNumero, EstadoVersion versionEstado,
                            boolean puedeAprobar, boolean bufeteDemostracion, Independencia independencia,
                            List<Bloqueo> bloqueos, List<Bloqueo> advertencias) { }

    /** Resultado de aprobar u observar el expediente (REV-06/07). */
    public record ResultadoExpediente(UUID expedienteId, String codigo, UUID versionId, int versionNumero,
                                      EstadoVersion versionEstado, Fase fase, Seguimiento seguimiento, int revision,
                                      boolean aprobacionDemostracion, UUID decisionId, String contenidoHash,
                                      List<Bloqueo> advertencias) { }

    /** Decision registrada (REV-09). */
    public record DecisionVista(UUID id, TipoDecisionRevision tipo, UUID versionId, int versionNumero, UUID requisitoId,
                                String requisitoCodigo, UUID adjuntoId, Persona revisor, String motivo,
                                String evidenciaHash, OffsetDateTime creadoEn) { }

    /** Version de subsanacion creada (REV-08): enlazada a su origen, que se conserva. */
    public record Subsanacion(UUID expedienteId, String codigo, UUID versionId, int numero, EstadoVersion estado,
                              UUID origenVersionId, int origenNumero, EstadoVersion origenEstado, Fase fase, int revision,
                              int adjuntosCopiados, int comprobacionesCopiadas) { }
}
