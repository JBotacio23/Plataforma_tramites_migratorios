package pa.tramites.portal.documentos.app;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.AdjuntoVista;
import pa.tramites.portal.documentos.dominio.EstadoAdjunto;
import pa.tramites.portal.documentos.dominio.OrigenAdjunto;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;

/**
 * Puerto de persistencia de adjuntos y de requisitos documentales. La visibilidad se decide en SQL con
 * {@code fn_nivel_expediente}; las escrituras las vigilan los triggers (version BORRADOR, mismo cliente, tipo).
 */
public interface AdjuntoRepositorio {

    /** Requisito documental de la version ACTUAL del expediente, con su adjunto activo (si existe). */
    record RequisitoCtx(UUID requisitoId, UUID versionId, int versionNumero, EstadoVersion versionEstado,
                        UUID expedienteId, UUID clienteId, boolean aplica, String tipo, Short tipoDocumentoId,
                        String tipoDocumentoCodigo, boolean exigeVigencia, String codigo, String nombre,
                        UUID adjuntoActivoId) { }

    /** Adjunto visible con los datos de su version y expediente (para decidir reemplazo / retiro). */
    record AdjuntoCtx(AdjuntoVista adjunto, EstadoVersion versionEstado, UUID clienteId, UUID documentoId,
                      Short tipoDocumentoId, boolean exigeVigencia) { }

    /** Item del paquete: adjunto activo cuyo documento esta DISPONIBLE. */
    record ItemPaquete(String requisitoCodigo, String requisitoNombre, UUID adjuntoId, UUID documentoId,
                       String nombreOriginal, String mime, int tamanoBytes, String sha256, String estado, String origen,
                       boolean vencido, String venceEn) { }

    /** Adjunto nuevo (nace EN_REVISION con coincidencia nula). */
    record Nuevo(UUID id, UUID bufeteId, UUID versionId, UUID requisitoId, UUID documentoId, OrigenAdjunto origen,
                 UUID reemplazaAdjuntoId, UUID creadoPor) { }

    Optional<RequisitoCtx> requisito(UUID bufeteId, UUID expedienteId, UUID requisitoId);

    /**
     * True si el mismo archivo (misma huella, o el mismo documento si {@code documentoId} no es nulo) ya esta adjunto
     * y activo en OTRO requisito de la misma version del expediente.
     */
    boolean archivoEnOtroRequisito(UUID bufeteId, UUID versionId, UUID requisitoId, String sha256Hex, UUID documentoId);

    List<RequisitoCtx> requisitosDocumentales(UUID bufeteId, UUID expedienteId);

    void insertar(Nuevo nuevo);

    Optional<AdjuntoCtx> visible(UUID bufeteId, UUID adjuntoId);

    Optional<AdjuntoVista> buscar(UUID bufeteId, UUID adjuntoId);

    /** Todos los adjuntos de la version (activos e historicos), del mas reciente al mas antiguo. */
    List<AdjuntoVista> deVersion(UUID bufeteId, UUID versionId);

    /** Cambia el estado (RETIRADO anota quien y cuando); devuelve filas afectadas. */
    int cambiarEstado(UUID bufeteId, UUID adjuntoId, EstadoAdjunto nuevo, UUID por, String observacion);

    /** Retira los adjuntos activos de versiones en BORRADOR de un documento rechazado; devuelve cuantos. */
    int retirarPorRechazo(UUID bufeteId, UUID documentoId, UUID por);

    /**
     * Sincroniza VENCIDO segun la vigencia efectiva (solo versiones BORRADOR / REMITIDA): marca los vencidos y
     * reactiva los que dejaron de estarlo. {@code documentoId} nulo = todo el bufete. Devuelve cuantos cambio.
     */
    int sincronizarVigencia(UUID bufeteId, UUID documentoId);

    List<ItemPaquete> paquete(UUID bufeteId, UUID versionId);
}
