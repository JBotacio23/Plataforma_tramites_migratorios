package pa.tramites.portal.revision.app;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pa.tramites.portal.documentos.dominio.EstadoAdjunto;
import pa.tramites.portal.expedientes.dominio.EstadoRequisito;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.expedientes.dominio.TipoHito;
import pa.tramites.portal.revision.dominio.PreflightEvaluador.FilaDocumento;
import pa.tramites.portal.revision.dominio.RevisionVistas.BandejaItem;
import pa.tramites.portal.revision.dominio.RevisionVistas.DecisionVista;
import pa.tramites.portal.revision.dominio.TipoDecisionRevision;

/**
 * Puerto de persistencia de la revision y la subsanacion. Exige transaccion con contexto de bufete (RLS). {@code base}
 * con {@code bloquear} toma el candado de la fila del expediente: serializa remitir / aprobar / observar concurrentes.
 */
public interface RevisionRepositorio {

    /** Expediente con su version ACTUAL y lo necesario para decidir. */
    record BaseRevision(UUID expedienteId, String codigo, UUID clienteId, String clienteNombre, UUID responsableId,
                        UUID revisorId, Fase fase, Seguimiento seguimiento, boolean cerrado, int revision, UUID versionId,
                        int versionNumero, EstadoVersion versionEstado, int versionRevision, int datosRevision,
                        byte[] contenidoHash, boolean bufeteDemostracion) { }

    Optional<BaseRevision> base(UUID bufeteId, UUID expedienteId, boolean bloquear);

    /** Usuarios que prepararon la version (insumo de la independencia del revisor, G-21). */
    Set<UUID> preparadores(UUID bufeteId, UUID versionId);

    /** Lineas {@code codigo:sha256} de los adjuntos activos (parte de la huella del contenido congelado). */
    List<String> lineasAdjuntos(UUID bufeteId, UUID versionId);

    /** Lineas {@code codigo:estado:origen:hash} de las comprobaciones vigentes (parte de la huella). */
    List<String> lineasComprobaciones(UUID bufeteId, UUID versionId);

    /** Requisitos documentales de la version con su adjunto activo, seguridad y vigencia efectiva. */
    List<FilaDocumento> filasDocumentos(UUID bufeteId, UUID versionId);

    int remitirVersion(UUID bufeteId, UUID versionId, byte[] hash, UUID por, int revisionVersion);

    /** Fija la fase (puede ser la misma) y avanza la revision del expediente; 0 = revision obsoleta. */
    int fijarFase(UUID bufeteId, UUID expedienteId, Fase fase, int revision);

    void hito(UUID bufeteId, UUID expedienteId, UUID versionId, TipoHito tipo);

    UUID insertarDecision(UUID bufeteId, UUID expedienteId, UUID versionId, TipoDecisionRevision tipo, UUID requisitoId,
                          UUID adjuntoId, UUID revisor, String motivo, byte[] evidenciaHash);

    int marcarAprobada(UUID bufeteId, UUID versionId, UUID por, boolean demostracion);

    int marcarObservada(UUID bufeteId, UUID versionId);

    /** Acepta u observa el adjunto registrando quien y cuando (el trigger valida la transicion). */
    int revisarAdjunto(UUID bufeteId, UUID adjuntoId, EstadoAdjunto nuevo, UUID por, String observacion);

    Optional<EstadoRequisito> estadoRequisito(UUID bufeteId, UUID requisitoId);

    List<DecisionVista> decisiones(UUID bufeteId, UUID expedienteId);

    List<BandejaItem> bandeja(UUID bufeteId, int pagina, int tamano);

    long contarBandeja(UUID bufeteId);

    // ===== subsanacion =====

    int superarVersion(UUID bufeteId, UUID versionId);

    /** Crea la version BORRADOR enlazada (copia datos y requisitos); devuelve su numero. */
    int crearVersionSubsanacion(UUID bufeteId, UUID origenVersionId, UUID nuevaVersionId);

    /** Copia los adjuntos aceptados o en revision de la version de origen (no los observados); devuelve cuantos. */
    int copiarAdjuntos(UUID bufeteId, UUID origen, UUID nueva, UUID por);

    /** La version nueva pasa a ser la version actual del expediente (FK diferida). */
    int apuntarVersionActual(UUID bufeteId, UUID expedienteId, UUID versionId);

    /** True si la ultima notificacion del SNM exige subsanar y aun no se abrio una version posterior. */
    boolean subsanacionSolicitada(UUID bufeteId, UUID expedienteId);
}
