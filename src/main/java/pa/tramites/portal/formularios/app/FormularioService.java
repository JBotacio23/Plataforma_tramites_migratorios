package pa.tramites.portal.formularios.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.catalogo.app.CatalogoRepositorio;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Campo;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Requisito;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Seccion;
import pa.tramites.portal.catalogo.dominio.TipoRequisito;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.expedientes.app.PreparacionExpediente;
import pa.tramites.portal.expedientes.app.PreparacionExpediente.Contexto;
import pa.tramites.portal.expedientes.dominio.EstadoRequisito;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.formularios.app.FormularioRepositorio.RequisitoFila;
import pa.tramites.portal.formularios.app.FormularioRepositorio.VersionTrabajo;
import pa.tramites.portal.formularios.dominio.FormularioVistas.CampoVista;
import pa.tramites.portal.formularios.dominio.FormularioVistas.Faltante;
import pa.tramites.portal.formularios.dominio.FormularioVistas.FormularioFijado;
import pa.tramites.portal.formularios.dominio.FormularioVistas.FormularioVista;
import pa.tramites.portal.formularios.dominio.FormularioVistas.ModalidadInfo;
import pa.tramites.portal.formularios.dominio.FormularioVistas.RequisitoVista;
import pa.tramites.portal.formularios.dominio.FormularioVistas.SeccionVista;
import pa.tramites.portal.formularios.dominio.FormularioVistas.ValidacionVista;
import pa.tramites.portal.formularios.dominio.FormularioVistas.VersionInfo;
import pa.tramites.portal.formularios.dominio.FormularioVistas.VersionResumen;
import pa.tramites.portal.formularios.dominio.MotorFormulario;
import pa.tramites.portal.formularios.dominio.MotorFormulario.EstadoCampo;
import pa.tramites.portal.formularios.dominio.MotorFormulario.Resultado;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.UsuarioSesion;
import pa.tramites.portal.verificaciones.app.VerificacionService;

/**
 * Formularios dinamicos de los expedientes (FRM-01..05; HU-045..055, 031, 085). El esquema es el del catalogo fijado al
 * abrir el caso (HU-056). Guardar admite borradores incompletos pero NO valores invalidos: ante cualquier error no se
 * guarda nada (HU-052, 053). Cada guardado registra al preparador, recalcula que requisitos aplican y, si cambian los
 * parametros de una verificacion, incrementa {@code datos_revision} (D07).
 */
@Service
@Transactional
public class FormularioService {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String OBJ_EXPEDIENTE = "EXPEDIENTE";
    private static final String ANCLA_CAMPO = "campo-";
    private static final String ANCLA_REQUISITO = "requisito-";
    private static final String TIPO_FALTANTE_CAMPO = "CAMPO";
    private static final TypeReference<Map<String, Object>> MAPA = new TypeReference<>() { };

    /** Esquema del catalogo de una version de formulario. */
    private record Esquema(List<Seccion> secciones, List<Requisito> requisitos) { }

    private final PreparacionExpediente preparacion;
    private final FormularioRepositorio repo;
    private final CatalogoRepositorio catalogo;
    private final AuditoriaService auditoria;
    private final VerificacionService verificaciones;
    private final ObjectMapper mapper;

    public FormularioService(PreparacionExpediente preparacion, FormularioRepositorio repo, CatalogoRepositorio catalogo,
                             AuditoriaService auditoria, VerificacionService verificaciones, ObjectMapper mapper) {
        this.preparacion = preparacion;
        this.repo = repo;
        this.catalogo = catalogo;
        this.auditoria = auditoria;
        this.verificaciones = verificaciones;
        this.mapper = mapper;
    }

    // ===== FRM-01 =====

    @Transactional(readOnly = true)
    public FormularioVista ver(UsuarioSesion u, UUID expedienteId) {
        Contexto ctx = preparacion.lectura(expedienteId);
        VersionTrabajo v = version(ctx, expedienteId);
        return vista(u, ctx, expedienteId, v, List.of());
    }

    // ===== FRM-02 =====

    public FormularioVista guardar(UsuarioSesion u, UUID expedienteId, Map<String, Object> entrada, int revision) {
        Contexto ctx = preparacion.preparacion(u, expedienteId, Permiso.PREPARAR_BORRADOR);
        VersionTrabajo v = version(ctx, expedienteId);
        if (v.estado() != EstadoVersion.BORRADOR) {
            throw ApiException.conflicto("VERSION_NO_EDITABLE",
                    "La versión ya fue remitida; para corregir se abre una nueva versión.");
        }
        if (v.revision() != revision) {
            throw ApiException.conflictoRevision(v.revision());
        }
        Esquema esquema = esquema(v.formularioVersionId());
        Resultado r = MotorFormulario.evaluar(esquema.secciones(), esquema.requisitos(), entrada,
                LocalDate.now(PANAMA), paises());
        if (!r.errores().isEmpty()) {
            throw ApiException.invalido("VALIDACION", "Revise los campos indicados; no se guardó nada.",
                    r.errores().stream().map(e -> new ApiException.Campo(e.campo(), e.mensaje())).toList());
        }
        JsonNode anteriores = leerArbol(v.datosJson());
        JsonNode nuevos = leerArbol(escribir(r.datos()));
        if (anteriores.equals(nuevos)) {
            return vista(u, ctx, expedienteId, v, r.descartados());
        }
        boolean cambianParametros = parametrosCambian(esquema.requisitos(), anteriores, nuevos);
        if (repo.guardarDatos(ctx.bufeteId(), v.versionId(), escribir(r.datos()), cambianParametros, revision) == 0) {
            throw ApiException.conflictoRevision(version(ctx, expedienteId).revision());
        }
        repo.registrarPreparador(ctx.bufeteId(), v.versionId(), u.usuarioId());
        recalcularAplicables(ctx, v.versionId(), r);
        if (cambianParametros) {
            // D07 / HU-085: una respuesta anterior de la entidad no valida datos modificados.
            verificaciones.invalidarPorCambio(u, ctx.bufeteId(), expedienteId);
        }
        List<String> cambiados = camposCambiados(anteriores, nuevos);
        auditoria.registrarDe(u, Acciones.FORMULARIO_GUARDADO, OBJ_EXPEDIENTE, expedienteId,
                Map.of("version", v.numero(), "camposCambiados", cambiados, "descartados", r.descartados().size(),
                        "parametrosDeVerificacionCambiaron", cambianParametros));
        return vista(u, ctx, expedienteId, version(ctx, expedienteId), r.descartados());
    }

    // ===== FRM-03 =====

    @Transactional(readOnly = true)
    public ValidacionVista validar(UsuarioSesion u, UUID expedienteId, Map<String, Object> entrada) {
        Contexto ctx = preparacion.preparacion(u, expedienteId, Permiso.PREPARAR_BORRADOR);
        VersionTrabajo v = version(ctx, expedienteId);
        Esquema esquema = esquema(v.formularioVersionId());
        Resultado r = MotorFormulario.evaluar(esquema.secciones(), esquema.requisitos(), entrada,
                LocalDate.now(PANAMA), paises());
        return new ValidacionVista(r.errores().isEmpty(), r.errores(), faltantesDeCampos(r), r.descartados());
    }

    // ===== FRM-04 =====

    @Transactional(readOnly = true)
    public List<Faltante> faltantes(UsuarioSesion u, UUID expedienteId) {
        Contexto ctx = preparacion.lectura(expedienteId);
        VersionTrabajo v = version(ctx, expedienteId);
        return faltantesDe(esquema(v.formularioVersionId()), v, ctx);
    }

    // ===== FRM-05 =====

    @Transactional(readOnly = true)
    public List<VersionResumen> versiones(UsuarioSesion u, UUID expedienteId) {
        Contexto ctx = preparacion.lectura(expedienteId);
        return repo.versiones(ctx.bufeteId(), expedienteId);
    }

    // ===== internos =====

    private VersionTrabajo version(Contexto ctx, UUID expedienteId) {
        return repo.versionActual(ctx.bufeteId(), expedienteId).orElseThrow(ApiException::noEncontrado);
    }

    private Esquema esquema(UUID formularioVersionId) {
        return new Esquema(catalogo.secciones(formularioVersionId), catalogo.requisitos(formularioVersionId));
    }

    private Set<String> paises() {
        return catalogo.nacionalidades().stream().map(n -> n.iso3()).collect(Collectors.toSet());
    }

    /** Relee lo guardado sin reaplicar reglas relativas a "hoy" (un valor valido ayer no debe desaparecer hoy). */
    private Resultado relectura(Esquema esquema, Map<String, Object> datos) {
        return MotorFormulario.evaluar(esquema.secciones(), esquema.requisitos(), datos, null, paises());
    }

    private FormularioVista vista(UsuarioSesion u, Contexto ctx, UUID expedienteId, VersionTrabajo v,
                                  List<String> descartados) {
        Esquema esquema = esquema(v.formularioVersionId());
        Map<String, Object> datos = leerMapa(v.datosJson());
        Resultado r = relectura(esquema, datos);
        List<RequisitoFila> filas = repo.requisitos(ctx.bufeteId(), v.versionId());
        boolean editable = v.estado() == EstadoVersion.BORRADOR && preparacion.puedePreparar(u, ctx, Permiso.PREPARAR_BORRADOR);
        FormularioFijado fijado = repo.formularioFijado(v.formularioVersionId()).orElseThrow(ApiException::noEncontrado);
        List<SeccionVista> secciones = new ArrayList<>();
        for (Seccion s : esquema.secciones()) {
            List<CampoVista> campos = new ArrayList<>();
            for (Campo c : s.campos()) {
                EstadoCampo e = r.estados().get(c.clave());
                campos.add(new CampoVista(c.id(), c.clave(), c.etiqueta(), c.ayuda(), c.tipo(), c.requerido(),
                        e.requerido(), e.visible(), c.requeridoSi(), c.visibleSi(), c.opciones(), c.unidad(), c.minNum(),
                        c.maxNum(), c.reglaFecha(), c.reglaFechaRef(), c.monedaCampo(), c.aValidar(),
                        e.visible() ? datos.get(c.clave()) : null));
            }
            secciones.add(new SeccionVista(s.codigo(), s.titulo(), s.orden(), campos));
        }
        List<RequisitoVista> requisitos = requisitosVista(esquema, filas);
        return new FormularioVista(expedienteId, v.codigoExpediente(),
                new ModalidadInfo(v.modalidadId(), v.modalidadCodigo(), v.modalidadNombre(), v.esResidencia()), fijado,
                new VersionInfo(v.versionId(), v.numero(), v.estado(), v.revision(), v.datosRevision()), editable,
                secciones, requisitos, faltantesDe(esquema, v, ctx), datos, descartados);
    }

    private static List<RequisitoVista> requisitosVista(Esquema esquema, List<RequisitoFila> filas) {
        Map<UUID, RequisitoFila> porDef = new LinkedHashMap<>();
        filas.forEach(f -> porDef.put(f.requisitoDefId(), f));
        List<RequisitoVista> lista = new ArrayList<>();
        for (Requisito d : esquema.requisitos()) {
            RequisitoFila f = porDef.get(d.id());
            if (f != null) {
                lista.add(new RequisitoVista(f.requisitoId(), d.codigo(), d.nombre(), d.tipo().name(), d.obligatorio(),
                        f.aplica(), f.estado(), f.observacion(), d.campoClave(), d.tipoDocumento(), d.exigeVigencia(),
                        d.aplicaSi(), d.entidad(), d.parametrosCampos(), ANCLA_REQUISITO + f.requisitoId()));
            }
        }
        return lista;
    }

    private List<Faltante> faltantesDe(Esquema esquema, VersionTrabajo v, Contexto ctx) {
        Resultado r = relectura(esquema, leerMapa(v.datosJson()));
        List<Faltante> faltantes = new ArrayList<>(faltantesDeCampos(r));
        Map<UUID, RequisitoFila> porDef = new LinkedHashMap<>();
        repo.requisitos(ctx.bufeteId(), v.versionId()).forEach(f -> porDef.put(f.requisitoDefId(), f));
        for (Requisito d : esquema.requisitos()) {
            RequisitoFila f = porDef.get(d.id());
            if (f != null && d.obligatorio() && f.aplica() && f.estado() == EstadoRequisito.SIN_EVIDENCIA) {
                String tipo = d.tipo() == TipoRequisito.DOCUMENTO ? "ADJUNTO" : "VERIFICACION";
                faltantes.add(new Faltante(tipo, d.codigo(), d.nombre(), null, f.requisitoId(),
                        ANCLA_REQUISITO + f.requisitoId()));
            }
        }
        return faltantes;
    }

    private static List<Faltante> faltantesDeCampos(Resultado r) {
        return r.faltantes().stream()
                .map(f -> new Faltante(TIPO_FALTANTE_CAMPO, f.clave(), f.etiqueta(), f.seccion(), null,
                        ANCLA_CAMPO + f.clave()))
                .toList();
    }

    /** Cambia la aplicabilidad de los requisitos que dejaron de aplicar (o volvieron a aplicar) tras el guardado. */
    private void recalcularAplicables(Contexto ctx, UUID versionId, Resultado r) {
        for (RequisitoFila fila : repo.requisitos(ctx.bufeteId(), versionId)) {
            Boolean aplica = r.aplica().get(fila.requisitoDefId());
            if (aplica != null && aplica != fila.aplica()) {
                repo.fijarAplica(ctx.bufeteId(), fila.requisitoId(), aplica);
            }
        }
    }

    /** D07: True si cambia el valor de algun campo que una verificacion transmite a la entidad. */
    private static boolean parametrosCambian(List<Requisito> requisitos, JsonNode anteriores, JsonNode nuevos) {
        for (Requisito r : requisitos) {
            if (r.tipo() != TipoRequisito.VERIFICACION || r.parametrosCampos() == null) {
                continue;
            }
            for (String clave : r.parametrosCampos()) {
                if (!Objects.equals(anteriores.get(clave), nuevos.get(clave))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Solo NOMBRES de campos (minimizacion): nunca los valores. */
    private static List<String> camposCambiados(JsonNode anteriores, JsonNode nuevos) {
        Set<String> claves = new LinkedHashSet<>();
        anteriores.fieldNames().forEachRemaining(claves::add);
        nuevos.fieldNames().forEachRemaining(claves::add);
        return claves.stream().filter(k -> !Objects.equals(anteriores.get(k), nuevos.get(k))).sorted().toList();
    }

    private String escribir(Map<String, Object> datos) {
        try {
            return mapper.writeValueAsString(datos);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Datos de formulario no serializables", e);
        }
    }

    private JsonNode leerArbol(String json) {
        try {
            return mapper.readTree(json == null || json.isBlank() ? "{}" : json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Datos de formulario ilegibles", e);
        }
    }

    private Map<String, Object> leerMapa(String json) {
        try {
            return mapper.readValue(json == null || json.isBlank() ? "{}" : json, MAPA);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Datos de formulario ilegibles", e);
        }
    }
}
