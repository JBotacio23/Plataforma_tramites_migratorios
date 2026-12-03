package pa.tramites.portal.documentos.app;

import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.Identificador;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.DocumentoVista;
import pa.tramites.portal.documentos.dominio.EstadoSeguridad;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Descarga de archivos (DOC-02, DOC-16; HU-062, 070). Un identificador mal formado, inexistente, de otro bufete o de un
 * documento sin relacion con la sesion se responde IGUAL: 404 sin datos (caso de seguridad 2). Solo se entrega un
 * documento DISPONIBLE; en cuarentena o rechazado, nunca. Se verifica la huella antes de servir.
 */
@Service
@Transactional
public class DescargaService {

    private static final Logger LOG = LoggerFactory.getLogger(DescargaService.class);

    /** Archivo a entregar: metadatos seguros (tipo detectado, nombre saneado) y contenido. */
    public record Descarga(String nombre, String mime, String sha256, ByteArrayResource contenido) { }

    private final AutorizacionRecurso autorizacion;
    private final AdjuntoRepositorio adjuntos;
    private final DocumentoRepositorio documentos;
    private final AlmacenDocumental almacen;
    private final HuellaService huella;
    private final AuditoriaService auditoria;

    public DescargaService(AutorizacionRecurso autorizacion, AdjuntoRepositorio adjuntos, DocumentoRepositorio documentos,
                           AlmacenDocumental almacen, HuellaService huella, AuditoriaService auditoria) {
        this.autorizacion = autorizacion;
        this.adjuntos = adjuntos;
        this.documentos = documentos;
        this.almacen = almacen;
        this.huella = huella;
        this.auditoria = auditoria;
    }

    /** DOC-02: por identificador de adjunto (relacion con el expediente). */
    public Descarga porAdjunto(UsuarioSesion u, String idTexto) {
        UUID id = Identificador.uuidONoEncontrado(idTexto);
        UUID bufete = autorizacion.bufeteDeSesion();
        UUID documentoId = adjuntos.visible(bufete, id).orElseThrow(ApiException::noEncontrado).documentoId();
        return entregar(u, bufete, documentoId, id);
    }

    /** DOC-16: por identificador de documento (repositorio del cliente, poder, revision). */
    public Descarga porDocumento(UsuarioSesion u, String idTexto) {
        UUID id = Identificador.uuidONoEncontrado(idTexto);
        UUID bufete = autorizacion.bufeteDeSesion();
        documentos.visible(bufete, id).orElseThrow(ApiException::noEncontrado);
        return entregar(u, bufete, id, null);
    }

    private Descarga entregar(UsuarioSesion u, UUID bufete, UUID documentoId, UUID adjuntoId) {
        DocumentoVista d = documentos.buscar(bufete, documentoId).orElseThrow(ApiException::noEncontrado);
        if (d.estadoSeguridad() != EstadoSeguridad.DISPONIBLE) {
            throw ApiException.conflicto("ARCHIVO_NO_DISPONIBLE",
                    "El archivo no está disponible: está en cuarentena o fue rechazado por seguridad.")
                    .con("estadoSeguridad", d.estadoSeguridad().name());
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(d.tamanoBytes());
        if (!almacen.leer(bufete, documentoId, bytes)) {
            throw ApiException.noEncontrado();
        }
        byte[] contenido = bytes.toByteArray();
        if (!huella.sha256Hex(contenido).equals(d.sha256())) {
            LOG.error("Integridad del documento {} comprometida: la huella no coincide", documentoId);
            throw new IllegalStateException("La huella del documento no coincide con su contenido");
        }
        auditoria.registrarDe(u, Acciones.DOCUMENTO_DESCARGADO, "DOCUMENTO", documentoId,
                Map.of("adjuntoId", adjuntoId == null ? "" : adjuntoId.toString(), "tamanoBytes", contenido.length));
        return new Descarga(d.nombreOriginal(), d.mime(), d.sha256(), new ByteArrayResource(contenido));
    }
}
