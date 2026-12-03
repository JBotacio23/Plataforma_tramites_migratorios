package pa.tramites.portal.poder.app;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.documentos.app.DocumentoRepositorio;
import pa.tramites.portal.documentos.app.IngestaArchivo;
import pa.tramites.portal.documentos.dominio.ArchivoEntrante;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.DocumentoVista;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.ResultadoSubida;
import pa.tramites.portal.documentos.dominio.EstadoSeguridad;
import pa.tramites.portal.poder.app.PoderRepositorio.Fila;
import pa.tramites.portal.poder.dominio.EstadoRepresentacion;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.NivelAcceso;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Documento del poder (POD-02; HU-034): el archivo es un documento del cliente (mismos controles que cualquier
 * adjunto: tipo real, huella, cuarentena) que se vincula al poder mientras esta EN_REVISION. Quien puede adjuntarlo:
 * quien registro el poder o quien ve la ficha completa del cliente.
 */
@Service
@Transactional
public class PoderDocumentoService {

    private static final String TIPO_PODER = "PODER_REPRESENTACION";

    private final PoderRepositorio poderes;
    private final DocumentoRepositorio documentos;
    private final IngestaArchivo ingesta;
    private final AutorizacionRecurso autorizacion;
    private final AuditoriaService auditoria;

    public PoderDocumentoService(PoderRepositorio poderes, DocumentoRepositorio documentos, IngestaArchivo ingesta,
                                 AutorizacionRecurso autorizacion, AuditoriaService auditoria) {
        this.poderes = poderes;
        this.documentos = documentos;
        this.ingesta = ingesta;
        this.autorizacion = autorizacion;
        this.auditoria = auditoria;
    }

    public ResultadoSubida adjuntar(UsuarioSesion u, UUID poderId, ArchivoEntrante archivo, LocalDate emitidoEn,
                                    LocalDate venceEn) {
        UUID bufete = autorizacion.bufeteDeSesion();
        Fila p = poderes.visible(bufete, poderId).orElseThrow(ApiException::noEncontrado);
        autorizacion.exigir(Permiso.REGISTRAR_PODER);
        boolean fichaCompleta = autorizacion.nivelClienteSiExiste(p.clienteId()).filter(NivelAcceso::fichaCompleta).isPresent();
        if (!u.usuarioId().equals(p.registradaPorId()) && !fichaCompleta) {
            throw ApiException.prohibido("Su relación con el cliente no permite adjuntar el documento del poder.");
        }
        if (p.estado() != EstadoRepresentacion.EN_REVISION) {
            throw ApiException.conflicto("PODER_NO_EDITABLE", "El documento solo se adjunta mientras el poder está en revisión.");
        }
        if (emitidoEn != null && venceEn != null && venceEn.isBefore(emitidoEn)) {
            throw ApiException.invalido("VALIDACION", "El vencimiento no puede ser anterior a la emisión.",
                    List.of(new ApiException.Campo("venceEn", "Debe ser igual o posterior a la emisión")));
        }
        short tipo = documentos.tipoDocumentoId(TIPO_PODER).orElseThrow(ApiException::noEncontrado);
        IngestaArchivo.Salida s = ingesta.recibir(new IngestaArchivo.Entrada(u, p.clienteId(), tipo, archivo, emitidoEn,
                venceEn, null, 1));
        if (s.estado() != EstadoSeguridad.RECHAZADO
                && poderes.fijarDocumento(bufete, poderId, s.documentoId(), p.revision()) == 0) {
            throw ApiException.conflictoRevision(poderes.buscar(bufete, poderId).orElseThrow(ApiException::noEncontrado).revision());
        }
        DocumentoVista d = documentos.buscar(bufete, s.documentoId()).orElseThrow(ApiException::noEncontrado);
        if (s.estado() != EstadoSeguridad.RECHAZADO) {
            auditoria.registrarDe(u, Acciones.PODER_DOCUMENTO_ADJUNTADO, "PODER", poderId,
                    Map.of("documentoId", s.documentoId().toString(), "estadoSeguridad", s.estado().name()));
        }
        return new ResultadoSubida(d, null, s.estado() == EstadoSeguridad.RECHAZADO, s.motivo(), s.duplicadoDe());
    }
}
