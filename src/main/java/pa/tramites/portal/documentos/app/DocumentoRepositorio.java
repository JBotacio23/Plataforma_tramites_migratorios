package pa.tramites.portal.documentos.app;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.CuarentenaItem;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.DocumentoVista;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.TipoDoc;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.UsoDocumento;
import pa.tramites.portal.documentos.dominio.EstadoSeguridad;

/**
 * Puerto de persistencia de documentos (metadatos). El acceso se decide en SQL con {@code fn_nivel_documento}; los
 * metodos {@code visible/listar} filtran por esa relacion y {@code buscar} solo aplica RLS (uso interno ya autorizado).
 */
public interface DocumentoRepositorio {

    /** Documento nuevo: nace en CUARENTENA; la huella viaja en hexadecimal. */
    record Nuevo(UUID id, UUID bufeteId, UUID clienteId, short tipoDocumentoId, String nombreOriginal, String mime,
                 int tamanoBytes, String sha256Hex, LocalDate emitidoEn, LocalDate venceEn, int versionDoc,
                 UUID reemplazaDocumentoId, UUID subidoPor) { }

    /** Filtros de listado; {@code tokens} son palabras del nombre ya escapadas para LIKE. */
    record Filtro(UUID clienteId, String tipoCodigo, EstadoSeguridad estado, List<String> tokens) { }

    void insertar(Nuevo nuevo);

    Optional<DocumentoVista> visible(UUID bufeteId, UUID id);

    Optional<DocumentoVista> buscar(UUID bufeteId, UUID id);

    /** Otro documento del MISMO cliente con la misma huella que la sesion pueda ver (aviso de posible duplicado). */
    Optional<UUID> duplicadoEnCliente(UUID bufeteId, UUID clienteId, String sha256Hex, UUID excepto);

    /** CUARENTENA -> DISPONIBLE | RECHAZADO (0 = ya no estaba en cuarentena). */
    int resolver(UUID bufeteId, UUID id, EstadoSeguridad nuevo, String motivo, String analizador);

    /** El analisis no fue concluyente: el documento sigue en CUARENTENA; se anota quien analizo. */
    int anotarAnalisis(UUID bufeteId, UUID id, String analizador);

    /** Catalogacion (tipo, emision, vencimiento); {@code tipoDocumentoId} nulo conserva el tipo. */
    int catalogar(UUID bufeteId, UUID id, Short tipoDocumentoId, LocalDate emitidoEn, LocalDate venceEn);

    List<DocumentoVista> listar(UUID bufeteId, Filtro filtro, int pagina, int tamano);

    long contar(UUID bufeteId, Filtro filtro);

    /** Documentos de la cadena de reemplazos de {@code id} (versiones visibles), de la mas antigua a la nueva. */
    List<DocumentoVista> cadena(UUID bufeteId, UUID id);

    /** Usos del documento en expedientes visibles para la sesion. */
    List<UsoDocumento> usos(UUID bufeteId, UUID documentoId);

    List<CuarentenaItem> cuarentena(UUID bufeteId, int pagina, int tamano);

    long contarCuarentena(UUID bufeteId);

    Optional<CuarentenaItem> itemCuarentena(UUID bufeteId, UUID id);

    Optional<Short> tipoDocumentoId(String codigo);

    Optional<TipoDoc> tipoDeDocumento(short tipoDocumentoId);
}
