package pa.tramites.portal.catalogo.app;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Cambio;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.DetalleModalidad;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Formulario;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Modalidad;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Nacionalidad;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.TipoDocumento;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Version;
import pa.tramites.portal.comun.ApiException;

/**
 * Lectura del catalogo de tramites (CAT-01..06, HU-043, HU-044, HU-056). Cualquier sesion lee; RLS oculta los
 * borradores del proveedor. La configuracion es del proveedor y NO es interpretacion legal.
 */
@Service
@Transactional(readOnly = true)
public class CatalogoService {

    static final String AVISO_CONFIGURACION = "Configuración del proveedor, no interpretación legal. Valide siempre "
            + "contra la ficha oficial vigente del SNM antes de presentar.";

    private final CatalogoRepositorio repo;

    public CatalogoService(CatalogoRepositorio repo) {
        this.repo = repo;
    }

    public List<Modalidad> modalidades() {
        return repo.modalidades();
    }

    /** CAT-02: requisitos de la version vigente con su fuente oficial y fecha de revision (o "A validar"). */
    public DetalleModalidad detalle(short modalidadId) {
        Modalidad m = repo.modalidad(modalidadId).orElseThrow(ApiException::noEncontrado);
        Version v = repo.versionVigente(modalidadId).orElse(null);
        return new DetalleModalidad(m, v, v == null ? List.of() : repo.requisitos(v.id()), AVISO_CONFIGURACION);
    }

    /** CAT-03: esquema completo (secciones, campos, condiciones y requisitos) de una version. */
    public Formulario formulario(UUID versionId) {
        Version v = repo.version(versionId).orElseThrow(ApiException::noEncontrado);
        Modalidad m = repo.modalidad(v.modalidadId()).orElseThrow(ApiException::noEncontrado);
        return new Formulario(v, m, repo.secciones(versionId), repo.requisitos(versionId));
    }

    /** CAT-06: versiones de una modalidad; el expediente conserva la que se fijo al abrirlo (HU-056). */
    public List<Version> versiones(short modalidadId) {
        if (repo.modalidad(modalidadId).isEmpty()) {
            throw ApiException.noEncontrado();
        }
        return repo.versiones(modalidadId);
    }

    public List<Nacionalidad> nacionalidades() {
        return repo.nacionalidades();
    }

    public List<TipoDocumento> tiposDocumento() {
        return repo.tiposDocumento();
    }

    /** CAT-11: bitacora de cambios (solo el proveedor la ve; RLS). */
    public List<Cambio> cambios(UUID versionId) {
        if (repo.version(versionId).isEmpty()) {
            throw ApiException.noEncontrado();
        }
        return repo.cambios(versionId);
    }
}
