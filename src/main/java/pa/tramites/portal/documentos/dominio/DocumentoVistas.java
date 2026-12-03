package pa.tramites.portal.documentos.dominio;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import pa.tramites.portal.expedientes.dominio.EstadoRequisito;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Persona;

/**
 * Vistas de documentos y adjuntos (DOC-01..16). El contenido NUNCA viaja en estas vistas: solo metadatos. La huella
 * SHA-256 es un dato del propio documento; no existe ninguna consulta por huella (no es un repositorio publico).
 */
public final class DocumentoVistas {

    private DocumentoVistas() { }

    /** Tipo de documento del catalogo. */
    public record TipoDoc(String codigo, String nombre, boolean exigeVigencia) { }

    /**
     * Documento del cliente. {@code venceEfectivo}: la fecha declarada o emision + vigencia configurada del tipo.
     * {@code nivel}: relacion de la sesion con el documento (CLIENTE, EXPEDIENTE, REVISION, PODER, PODER_REVISION).
     */
    public record DocumentoVista(UUID id, UUID clienteId, String clienteNombre, TipoDoc tipo, String nombreOriginal,
                                 String mime, int tamanoBytes, String sha256, EstadoSeguridad estadoSeguridad,
                                 String motivoRechazo, LocalDate emitidoEn, LocalDate venceEn, LocalDate venceEfectivo,
                                 boolean vencido, int versionDoc, UUID reemplazaDocumentoId, Persona subidoPor,
                                 OffsetDateTime subidoEn, int usos, String nivel, boolean descargable) { }

    /**
     * Adjunto de un requisito. {@code coincide} es SIEMPRE nulo al recibirse (nunca true/false por la sola carga) y se
     * serializa como {@code null} explicito. {@code dejoDeAplicar}: el requisito ya no aplica al formulario guardado.
     */
    public record AdjuntoVista(UUID id, UUID expedienteId, UUID versionId, UUID requisitoId, String requisitoCodigo,
                               String requisitoNombre, UUID documentoId, EstadoAdjunto estado,
                               @JsonInclude(JsonInclude.Include.ALWAYS) Boolean coincide, OrigenAdjunto origen,
                               UUID reemplazaAdjuntoId, String observacion, EstadoSeguridad estadoSeguridad,
                               boolean vencido, boolean dejoDeAplicar, String nombreOriginal, String mime,
                               int tamanoBytes, String sha256, LocalDate emitidoEn, LocalDate venceEn, int versionDoc,
                               Persona creadoPor, OffsetDateTime creadoEn, OffsetDateTime retiradoEn) { }

    /** Requisito del expediente con su adjunto activo y el historial de adjuntos retirados. */
    public record RequisitoAdjuntos(UUID requisitoId, String codigo, String nombre, String tipo, boolean obligatorio,
                                    boolean aplica, EstadoRequisito estado, String tipoDocumento, boolean exigeVigencia,
                                    AdjuntoVista adjunto, List<AdjuntoVista> historial) { }

    /** Adjuntos de la version actual del expediente por requisito (DOC-05). */
    public record AdjuntosExpediente(UUID expedienteId, UUID versionId, int versionNumero, EstadoVersion versionEstado,
                                     boolean editable, List<RequisitoAdjuntos> requisitos) { }

    /** Tipo de archivo admitido. */
    public record TipoPermitido(String mime, List<String> extensiones, String etiqueta) { }

    /** Limites y tipos para el aviso previo al usuario (DOC-12). */
    public record Limites(long maxBytes, long maxMegabytes, List<TipoPermitido> tipos, String analizador,
                          long maxPaqueteBytes) { }

    /** Metadatos de un archivo en cuarentena o rechazado (DOC-13): sin nombre de archivo, sin cliente, sin contenido. */
    public record CuarentenaItem(UUID documentoId, EstadoSeguridad estado, String motivo, String tipoDocumento,
                                 int tamanoBytes, String huellaParcial, String analizador, OffsetDateTime analizadoEn,
                                 Persona subidoPor, OffsetDateTime subidoEn) { }

    /** Uso de un documento en un expediente: que archivo se uso en cada version / remision (DOC-09). */
    public record UsoDocumento(UUID adjuntoId, UUID expedienteId, String expedienteCodigo, int versionNumero,
                               EstadoVersion versionEstado, OffsetDateTime remitidaEn, EstadoAdjunto estadoAdjunto,
                               String requisitoCodigo) { }

    /** Version de un documento (cadena de reemplazos) con sus usos. */
    public record VersionDocumento(DocumentoVista documento, List<UsoDocumento> usos) { }

    /**
     * Resultado de recibir un archivo: documento (siempre) y adjunto (si se vinculo a un requisito). {@code rechazado}:
     * el analisis lo marco malicioso (nunca se sirve); {@code duplicadoDe}: otro documento del MISMO cliente con la
     * misma huella (solo si la sesion puede verlo).
     */
    public record ResultadoSubida(DocumentoVista documento, AdjuntoVista adjunto, boolean rechazado, String motivo,
                                  UUID duplicadoDe) { }
}
