package pa.tramites.portal.catalogo.app;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pa.tramites.portal.catalogo.dominio.AccionCatalogo;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Cambio;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Modalidad;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Nacionalidad;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Requisito;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Seccion;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.TipoDocumento;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Version;
import pa.tramites.portal.catalogo.dominio.Edicion;

/**
 * Puerto del catalogo de tramites (esquema {@code catalogo}). La lectura la filtra RLS (un borrador solo lo ve el
 * proveedor, salvo las ampliaciones); la escritura exige contexto de proveedor y solo toca versiones en borrador.
 */
public interface CatalogoRepositorio {

    List<Modalidad> modalidades();

    Optional<Modalidad> modalidad(short id);

    List<Version> versiones(short modalidadId);

    Optional<Version> version(UUID versionId);

    /** Version PUBLICADA de la modalidad o, si no hay, la de mayor numero visible. */
    Optional<Version> versionVigente(short modalidadId);

    List<Requisito> requisitos(UUID versionId);

    /** Secciones de la version con sus campos ya ordenados. */
    List<Seccion> secciones(UUID versionId);

    List<Nacionalidad> nacionalidades();

    List<TipoDocumento> tiposDocumento();

    Set<String> codigosTipoDocumento();

    // ===== escritura del proveedor =====

    /** Crea un borrador con el numero siguiente de la modalidad. */
    UUID crearVersion(short modalidadId, UUID proveedorId);

    /** Aplica los metadatos informados (nulos se conservan) a un BORRADOR; devuelve filas afectadas. */
    int actualizarMetadatos(UUID versionId, Edicion edicion);

    void borrarContenido(UUID versionId);

    void insertarSeccion(UUID versionId, Edicion.SeccionIn seccion);

    void insertarCampo(UUID versionId, Edicion.CampoIn campo);

    void insertarRequisito(UUID versionId, Edicion.RequisitoIn requisito);

    /** Cantidad de secciones, campos y requisitos de la version (en ese orden). */
    long[] contarContenido(UUID versionId);

    /** Retira la version publicada de la modalidad (si existe); devuelve cuantas. */
    int retirarPublicadaDe(short modalidadId);

    int publicar(UUID versionId, String fuente, String fuenteUrl, LocalDate fechaRevision, String aprobador, boolean aValidar);

    int retirar(UUID versionId);

    void registrarCambio(UUID versionId, UUID proveedorId, AccionCatalogo accion, String detalleJson, String fuente,
                         LocalDate fechaRevision, String aprobador);

    List<Cambio> cambios(UUID versionId);
}
