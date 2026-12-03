package pa.tramites.portal.documentos.app;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.Identificador;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.CuarentenaItem;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.DocumentoVista;
import pa.tramites.portal.documentos.dominio.EstadoSeguridad;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Bandeja de cuarentena del administrador (DOC-13, DOC-14; HU-070). Solo METADATOS: sin nombre de archivo, sin cliente y
 * sin contenido. Reanalizar vuelve a pasar un archivo en cuarentena por el analizador vigente (p. ej. ClamAV ya activo).
 */
@Service
@Transactional
public class CuarentenaService {

    private final AutorizacionRecurso autorizacion;
    private final DocumentoRepositorio documentos;
    private final IngestaArchivo ingesta;

    public CuarentenaService(AutorizacionRecurso autorizacion, DocumentoRepositorio documentos, IngestaArchivo ingesta) {
        this.autorizacion = autorizacion;
        this.documentos = documentos;
        this.ingesta = ingesta;
    }

    @Transactional(readOnly = true)
    public Pagina<CuarentenaItem> listar(int pagina, int tamano) {
        UUID bufete = autorizacion.bufeteDeSesion();
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        return new Pagina<>(documentos.cuarentena(bufete, p, t), p, t, documentos.contarCuarentena(bufete));
    }

    public CuarentenaItem reanalizar(UsuarioSesion admin, String idTexto) {
        UUID id = Identificador.uuidONoEncontrado(idTexto);
        UUID bufete = autorizacion.bufeteDeSesion();
        CuarentenaItem item = documentos.itemCuarentena(bufete, id).orElseThrow(ApiException::noEncontrado);
        if (item.estado() != EstadoSeguridad.CUARENTENA) {
            throw ApiException.conflicto("DOCUMENTO_NO_EN_CUARENTENA", "Solo se reanalizan archivos en cuarentena.");
        }
        DocumentoVista d = documentos.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
        ingesta.reanalizar(admin, id, d.mime());
        return documentos.itemCuarentena(bufete, id).orElseThrow(ApiException::noEncontrado);
    }
}
