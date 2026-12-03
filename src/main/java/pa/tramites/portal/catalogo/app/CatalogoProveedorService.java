package pa.tramites.portal.catalogo.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.catalogo.dominio.AccionCatalogo;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Requisito;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Seccion;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Version;
import pa.tramites.portal.catalogo.dominio.Edicion;
import pa.tramites.portal.catalogo.dominio.EntidadExterna;
import pa.tramites.portal.catalogo.dominio.EstadoFormulario;
import pa.tramites.portal.catalogo.dominio.ReglaFecha;
import pa.tramites.portal.catalogo.dominio.TipoCampo;
import pa.tramites.portal.catalogo.dominio.TipoRequisito;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Consola del proveedor para el catalogo (CAT-07..11, HU-057). Una version PUBLICADA es inmutable (trigger de BD): para
 * cambiar algo se crea una version nueva. Publicar exige fuente, fecha de revision y aprobador y NO altera los
 * expedientes existentes, que conservan la version fijada al abrirse (HU-056). Todo cambio queda en la bitacora.
 */
@Service
@Transactional
public class CatalogoProveedorService {

    private static final String C_MODALIDAD_ID = "modalidadId";

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String OBJ_VERSION = "FORMULARIO_VERSION";
    private static final String CAMPO_VERSION = "version";

    /** Datos obligatorios para publicar (HU-057). */
    public record Publicacion(String fuente, String fuenteUrl, LocalDate fechaRevision, String aprobador, Boolean aValidar) { }

    private final CatalogoRepositorio repo;
    private final AuditoriaService auditoria;
    private final ObjectMapper mapper;

    public CatalogoProveedorService(CatalogoRepositorio repo, AuditoriaService auditoria, ObjectMapper mapper) {
        this.repo = repo;
        this.auditoria = auditoria;
        this.mapper = mapper;
    }

    /** CAT-07: borrador nuevo con el contenido de {@code copiarDe} (o de la version vigente de la modalidad). */
    public Version crearVersion(UsuarioSesion p, short modalidadId, UUID copiarDe) {
        exigirProveedor(p);
        if (repo.modalidad(modalidadId).isEmpty()) {
            throw ApiException.noEncontrado();
        }
        Version base = copiarDe != null
                ? repo.version(copiarDe).filter(v -> v.modalidadId() == modalidadId).orElseThrow(ApiException::noEncontrado)
                : repo.versionVigente(modalidadId).orElse(null);
        UUID id = repo.crearVersion(modalidadId, p.usuarioId());
        if (base != null) {
            copiarContenido(base.id(), id);
        }
        Version creada = repo.version(id).orElseThrow(ApiException::noEncontrado);
        repo.registrarCambio(id, p.usuarioId(), AccionCatalogo.CREAR,
                json(Map.of(CAMPO_VERSION, creada.numero(), "copiadaDe", base == null ? "ninguna" : base.id().toString())),
                null, null, null);
        auditoria.registrarDe(p, Acciones.CATALOGO_VERSION_CREADA, OBJ_VERSION, id,
                Map.of(C_MODALIDAD_ID, modalidadId, CAMPO_VERSION, creada.numero()));
        return creada;
    }

    /** CAT-08: edita metadatos y/o reemplaza el contenido de un BORRADOR. */
    public Version editar(UsuarioSesion p, UUID versionId, Edicion edicion) {
        exigirProveedor(p);
        Version v = repo.version(versionId).orElseThrow(ApiException::noEncontrado);
        exigirBorrador(v);
        if (edicion.reemplazaContenido()) {
            validarContenido(edicion);
        }
        repo.actualizarMetadatos(versionId, edicion);
        if (edicion.reemplazaContenido()) {
            repo.borrarContenido(versionId);
            insertarContenido(versionId, edicion);
        }
        repo.registrarCambio(versionId, p.usuarioId(), AccionCatalogo.EDITAR,
                json(Map.of("contenido", edicion.reemplazaContenido(), "metadatos", edicion.fuente() != null
                        || edicion.aprobador() != null || edicion.fechaRevision() != null)), edicion.fuente(),
                edicion.fechaRevision(), edicion.aprobador());
        auditoria.registrarDe(p, Acciones.CATALOGO_VERSION_EDITADA, OBJ_VERSION, versionId,
                Map.of(CAMPO_VERSION, v.numero(), "contenido", edicion.reemplazaContenido()));
        return repo.version(versionId).orElseThrow(ApiException::noEncontrado);
    }

    /** CAT-09: publica (retira la vigente de la modalidad). No toca expedientes existentes. */
    public Version publicar(UsuarioSesion p, UUID versionId, Publicacion pub) {
        exigirProveedor(p);
        Version v = repo.version(versionId).orElseThrow(ApiException::noEncontrado);
        exigirBorrador(v);
        List<ApiException.Campo> faltan = new ArrayList<>();
        if (pub.fuente() == null || pub.fuente().isBlank()) {
            faltan.add(new ApiException.Campo("fuente", "La fuente oficial es obligatoria"));
        }
        if (pub.fechaRevision() == null) {
            faltan.add(new ApiException.Campo("fechaRevision", "La fecha de revisión es obligatoria"));
        } else if (pub.fechaRevision().isAfter(LocalDate.now(PANAMA))) {
            faltan.add(new ApiException.Campo("fechaRevision", "No puede ser una fecha futura"));
        }
        if (pub.aprobador() == null || pub.aprobador().isBlank()) {
            faltan.add(new ApiException.Campo("aprobador", "El aprobador es obligatorio"));
        }
        if (!faltan.isEmpty()) {
            throw ApiException.invalido("CATALOGO_FUENTE_REQUERIDA",
                    "Publicar exige fuente oficial, fecha de revisión y aprobador.", faltan);
        }
        long[] contenido = repo.contarContenido(versionId);
        if (contenido[0] == 0 || contenido[1] == 0 || contenido[2] == 0) {
            throw ApiException.invalido("CATALOGO_VACIO",
                    "La versión necesita al menos una sección, un campo y un requisito para publicarse.");
        }
        int retiradas = repo.retirarPublicadaDe(v.modalidadId());
        if (repo.publicar(versionId, pub.fuente().trim(), pub.fuenteUrl(), pub.fechaRevision(), pub.aprobador().trim(),
                pub.aValidar() == null || pub.aValidar()) == 0) {
            throw ApiException.conflicto("CATALOGO_INMUTABLE", "La versión ya no es un borrador.");
        }
        repo.registrarCambio(versionId, p.usuarioId(), AccionCatalogo.PUBLICAR,
                json(Map.of(CAMPO_VERSION, v.numero(), "versionesRetiradas", retiradas)), pub.fuente().trim(),
                pub.fechaRevision(), pub.aprobador().trim());
        auditoria.registrarDe(p, Acciones.CATALOGO_VERSION_PUBLICADA, OBJ_VERSION, versionId,
                Map.of(CAMPO_VERSION, v.numero(), C_MODALIDAD_ID, v.modalidadId(), "versionesRetiradas", retiradas));
        return repo.version(versionId).orElseThrow(ApiException::noEncontrado);
    }

    /** CAT-10: retira una version publicada (los expedientes que la usan la conservan). */
    public Version retirar(UsuarioSesion p, UUID versionId, String motivo) {
        exigirProveedor(p);
        Version v = repo.version(versionId).orElseThrow(ApiException::noEncontrado);
        if (v.estado() != EstadoFormulario.PUBLICADA) {
            throw ApiException.conflicto("CATALOGO_NO_PUBLICADA", "Solo se retira una versión publicada.");
        }
        if (repo.retirar(versionId) == 0) {
            throw ApiException.conflicto("CATALOGO_NO_PUBLICADA", "Solo se retira una versión publicada.");
        }
        repo.registrarCambio(versionId, p.usuarioId(), AccionCatalogo.RETIRAR,
                json(Map.of(CAMPO_VERSION, v.numero(), "motivo", motivo == null ? "" : motivo)), v.fuente(),
                v.fechaRevision(), v.aprobador());
        auditoria.registrarDe(p, Acciones.CATALOGO_VERSION_RETIRADA, OBJ_VERSION, versionId,
                Map.of(CAMPO_VERSION, v.numero(), C_MODALIDAD_ID, v.modalidadId()));
        return repo.version(versionId).orElseThrow(ApiException::noEncontrado);
    }

    // ===== apoyo =====

    private static void exigirProveedor(UsuarioSesion p) {
        if (!p.proveedor()) {
            throw ApiException.prohibido("Solo el proveedor administra el catálogo de trámites.");
        }
    }

    private static void exigirBorrador(Version v) {
        if (v.estado() != EstadoFormulario.BORRADOR_A_VALIDAR) {
            throw ApiException.conflicto("CATALOGO_INMUTABLE",
                    "Una versión publicada o retirada no se modifica; cree una versión nueva.");
        }
    }

    private void copiarContenido(UUID origen, UUID destino) {
        List<Seccion> secciones = repo.secciones(origen);
        for (Seccion s : secciones) {
            repo.insertarSeccion(destino, new Edicion.SeccionIn(s.codigo(), s.titulo(), s.orden()));
            s.campos().forEach(c -> repo.insertarCampo(destino, new Edicion.CampoIn(s.codigo(), c.clave(), c.etiqueta(),
                    c.ayuda(), c.tipo(), c.requerido(), c.requeridoSi(), c.visibleSi(), c.opciones(), c.unidad(),
                    c.minNum(), c.maxNum(), c.reglaFecha(), c.reglaFechaRef(), c.monedaCampo(), c.orden(), c.aValidar())));
        }
        for (Requisito r : repo.requisitos(origen)) {
            repo.insertarRequisito(destino, new Edicion.RequisitoIn(r.codigo(), r.nombre(), r.tipo(), r.obligatorio(),
                    r.aplicaSi(), r.campoClave(), r.tipoDocumento(),
                    r.exigeVigencia(), r.entidad() == null ? null : EntidadExterna.valueOf(r.entidad()),
                    r.verificacionTipo(), r.parametrosCampos(), r.aValidar(), r.orden()));
        }
    }

    private void insertarContenido(UUID versionId, Edicion e) {
        e.secciones().forEach(s -> repo.insertarSeccion(versionId, s));
        if (e.campos() != null) {
            e.campos().forEach(c -> repo.insertarCampo(versionId, c));
        }
        if (e.requisitos() != null) {
            e.requisitos().forEach(r -> repo.insertarRequisito(versionId, r));
        }
    }

    /** Valida coherencia interna del contenido (la BD valida ademas tipos, unicidad y claves foraneas). */
    private void validarContenido(Edicion e) {
        List<ApiException.Campo> errores = new ArrayList<>();
        Set<String> codigos = codigosDeSecciones(e.secciones(), errores);
        List<Edicion.CampoIn> campos = e.campos() == null ? List.of() : e.campos();
        Map<String, Edicion.CampoIn> claves = clavesDeCampos(campos, codigos, errores);
        for (Edicion.CampoIn c : campos) {
            validarCampo(c, claves, errores);
        }
        Set<String> requisitos = new HashSet<>();
        Set<String> tipos = repo.codigosTipoDocumento();
        List<Edicion.RequisitoIn> reqs = e.requisitos() == null ? List.of() : e.requisitos();
        for (Edicion.RequisitoIn r : reqs) {
            if (r.codigo() == null || r.codigo().isBlank() || !requisitos.add(r.codigo())) {
                errores.add(new ApiException.Campo("requisitos", "Código de requisito vacío o repetido: " + r.codigo()));
            }
            validarRequisito(r, claves, tipos, errores);
        }
        if (!errores.isEmpty()) {
            throw ApiException.invalido("CATALOGO_CONTENIDO_INVALIDO", "El contenido de la versión tiene errores.", errores);
        }
    }

    private static Set<String> codigosDeSecciones(List<Edicion.SeccionIn> secciones, List<ApiException.Campo> errores) {
        Set<String> codigos = new HashSet<>();
        for (Edicion.SeccionIn s : secciones) {
            if (s.codigo() == null || s.codigo().isBlank() || !codigos.add(s.codigo())) {
                errores.add(new ApiException.Campo("secciones", "Código de sección vacío o repetido: " + s.codigo()));
            }
        }
        return codigos;
    }

    private static Map<String, Edicion.CampoIn> clavesDeCampos(List<Edicion.CampoIn> campos, Set<String> codigos,
                                                               List<ApiException.Campo> errores) {
        Map<String, Edicion.CampoIn> claves = new LinkedHashMap<>();
        for (Edicion.CampoIn c : campos) {
            boolean claveValida = c.clave() != null && c.clave().matches("^[a-z][a-z0-9_]{1,59}$");
            if (!claveValida || claves.put(c.clave(), c) != null) {
                errores.add(new ApiException.Campo("campos", "Clave de campo no válida o repetida: " + c.clave()));
            } else if (!codigos.contains(c.seccion())) {
                errores.add(new ApiException.Campo("campos." + c.clave(), "La sección no existe: " + c.seccion()));
            }
        }
        return claves;
    }

    private static void validarCampo(Edicion.CampoIn c, Map<String, Edicion.CampoIn> claves,
                                     List<ApiException.Campo> errores) {
        String ref = "campos." + c.clave();
        if (c.tipo() == null) {
            errores.add(new ApiException.Campo(ref, "Tipo de campo obligatorio"));
            return;
        }
        boolean conOpciones = c.tipo() == TipoCampo.SELECCION || c.tipo() == TipoCampo.MULTISELECCION;
        if (conOpciones && (c.opciones() == null || !c.opciones().isArray() || c.opciones().isEmpty())) {
            errores.add(new ApiException.Campo(ref, "Los campos de selección necesitan opciones"));
        }
        if (c.minNum() != null && c.maxNum() != null && c.minNum().compareTo(c.maxNum()) > 0) {
            errores.add(new ApiException.Campo(ref, "El mínimo no puede superar al máximo"));
        }
        if (c.reglaFecha() == ReglaFecha.NO_ANTERIOR_A_CAMPO
                && (c.reglaFechaRef() == null || !claves.containsKey(c.reglaFechaRef()))) {
            errores.add(new ApiException.Campo(ref, "NO_ANTERIOR_A_CAMPO exige un campo de referencia existente"));
        }
        if (c.monedaCampo() != null && !claves.containsKey(c.monedaCampo())) {
            errores.add(new ApiException.Campo(ref, "El campo de moneda indicado no existe"));
        }
    }

    private static void validarRequisito(Edicion.RequisitoIn r, Map<String, Edicion.CampoIn> claves, Set<String> tipos,
                                         List<ApiException.Campo> errores) {
        String ref = "requisitos." + r.codigo();
        if (r.tipo() == TipoRequisito.DOCUMENTO) {
            if (r.tipoDocumento() == null || !tipos.contains(r.tipoDocumento()) || r.entidad() != null) {
                errores.add(new ApiException.Campo(ref, "Un requisito documental necesita un tipo de documento del catálogo"));
            }
        } else if (r.tipo() == TipoRequisito.VERIFICACION) {
            if (r.entidad() == null || r.verificacionTipo() == null || r.parametrosCampos() == null
                    || r.parametrosCampos().isEmpty()) {
                errores.add(new ApiException.Campo(ref,
                        "Una verificación necesita entidad, tipo y los campos mínimos que se transmiten"));
            } else if (!claves.keySet().containsAll(r.parametrosCampos())) {
                errores.add(new ApiException.Campo(ref, "Los parámetros deben ser claves de campos de la versión"));
            }
        } else {
            errores.add(new ApiException.Campo(ref, "Tipo de requisito obligatorio"));
        }
        if (r.campoClave() != null && !claves.containsKey(r.campoClave())) {
            errores.add(new ApiException.Campo(ref, "El campo asociado no existe"));
        }
    }

    private String json(Map<String, ?> valor) {
        try {
            return mapper.writeValueAsString(valor);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Detalle no serializable", ex);
        }
    }
}
