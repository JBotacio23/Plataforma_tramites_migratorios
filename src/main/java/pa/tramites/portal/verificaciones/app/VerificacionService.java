package pa.tramites.portal.verificaciones.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.catalogo.app.CatalogoRepositorio;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Campo;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Seccion;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.IdempotenciaService;
import pa.tramites.portal.comun.IdempotenciaService.Resultado;
import pa.tramites.portal.expedientes.app.PreparacionExpediente;
import pa.tramites.portal.expedientes.app.PreparacionExpediente.Contexto;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.formularios.app.FormularioRepositorio;
import pa.tramites.portal.formularios.app.FormularioRepositorio.VersionTrabajo;
import pa.tramites.portal.integraciones.app.IntegracionService;
import pa.tramites.portal.integraciones.dominio.ConfigIntegracion;
import pa.tramites.portal.poder.app.AutorizacionConsultaRepositorio;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.NivelAcceso;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.UsuarioSesion;
import pa.tramites.portal.verificaciones.app.VerificacionRepositorio.ConsultaFila;
import pa.tramites.portal.verificaciones.app.VerificacionRepositorio.IntentoFila;
import pa.tramites.portal.verificaciones.app.VerificacionRepositorio.Nueva;
import pa.tramites.portal.verificaciones.app.VerificacionRepositorio.RequisitoVer;
import pa.tramites.portal.verificaciones.dominio.ContratoMinimo;
import pa.tramites.portal.verificaciones.dominio.EstadoConsulta;
import pa.tramites.portal.verificaciones.dominio.FilaComprobacion;
import pa.tramites.portal.verificaciones.dominio.OrigenConsulta;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.CampoContrato;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.ConsultaVista;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.ContratoVista;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.HistorialConsulta;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.IntentoVista;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.RequisitoVerificacion;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.VerificacionesExpediente;

/**
 * Lectura, registro manual e invalidacion de comprobaciones (VER-02, 03, 05, 07; HU-072, 079..086, 089). Ejecutar la
 * consulta contra la entidad lo hace {@link AplicarVerificacionService} (fuera de transaccion). Solo la version en
 * BORRADOR se comprueba; una version remitida queda congelada (D07, HU-092).
 */
@Service
@Transactional
public class VerificacionService {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String OBJ_EXPEDIENTE = "EXPEDIENTE";
    private static final String LEYENDA = "Solo se envían a la entidad los campos listados; no se transmite ningún otro dato del expediente.";
    private static final TypeReference<Map<String, Object>> MAPA = new TypeReference<>() { };

    /** Comprobacion manual (VER-05): el abogado afirma el resultado con su fuente y referencia. */
    public record Manual(UUID requisitoId, String resultado, String fuente, String referencia) { }

    private final VerificacionRepositorio repo;
    private final PreparacionExpediente preparacion;
    private final AutorizacionRecurso autorizacion;
    private final FormularioRepositorio formularios;
    private final CatalogoRepositorio catalogo;
    private final AutorizacionConsultaRepositorio autorizaciones;
    private final IntegracionService integraciones;
    private final AuditoriaService auditoria;
    private final IdempotenciaService idempotencia;
    private final ObjectMapper mapper;

    public VerificacionService(VerificacionRepositorio repo, PreparacionExpediente preparacion, AutorizacionRecurso autorizacion,
                               FormularioRepositorio formularios, CatalogoRepositorio catalogo,
                               AutorizacionConsultaRepositorio autorizaciones, IntegracionService integraciones,
                               AuditoriaService auditoria, IdempotenciaService idempotencia, ObjectMapper mapper) {
        this.repo = repo;
        this.preparacion = preparacion;
        this.autorizacion = autorizacion;
        this.formularios = formularios;
        this.catalogo = catalogo;
        this.autorizaciones = autorizaciones;
        this.integraciones = integraciones;
        this.auditoria = auditoria;
        this.idempotencia = idempotencia;
        this.mapper = mapper;
    }

    // ===== VER-02 =====

    @Transactional(readOnly = true)
    public VerificacionesExpediente ver(UsuarioSesion u, UUID expedienteId) {
        Contexto ctx = preparacion.lectura(expedienteId);
        VersionTrabajo v = version(ctx, expedienteId);
        Map<String, Object> datos = leer(v.datosJson());
        Map<String, ConfigIntegracion> configs = configs();
        Map<UUID, ConsultaFila> vigentes = new HashMap<>();
        repo.vigentesDeVersion(ctx.bufeteId(), v.versionId()).forEach(c -> vigentes.put(c.requisitoId(), c));
        boolean puedeEjecutar = preparacion.puedePreparar(u, ctx, Permiso.EJECUTAR_COMPROBACION)
                && (ctx.nivel() == NivelAcceso.TITULAR || ctx.nivel() == NivelAcceso.RESPONSABLE);
        LocalDate hoy = LocalDate.now(PANAMA);
        List<RequisitoVerificacion> items = new ArrayList<>();
        for (RequisitoVer r : repo.requisitos(ctx.bufeteId(), expedienteId)) {
            ConfigIntegracion cfg = configs.get(r.entidad());
            ConsultaFila c = vigentes.get(r.requisitoId());
            boolean autorizada = autorizaciones.hayVigente(ctx.bufeteId(), r.clienteId(), r.entidad(), hoy);
            String bloqueo = bloqueo(puedeEjecutar, v.estado(), r, autorizada, datos);
            items.add(new RequisitoVerificacion(r.requisitoId(), r.codigo(), r.nombre(), r.entidad(), r.verificacionTipo(),
                    r.obligatorio(), r.aplica(), r.parametrosCampos(),
                    c == null ? null : ConsultaVistas.aVista(c, cfg.maxIntentos()),
                    c == null ? "SIN_COMPROBAR" : c.estado().name(), cfg.modo(), autorizada, bloqueo == null, bloqueo));
        }
        return new VerificacionesExpediente(expedienteId, v.versionId(), v.numero(), v.estado(), v.datosRevision(),
                v.estado() == EstadoVersion.BORRADOR, items);
    }

    // ===== VER-03 =====

    @Transactional(readOnly = true)
    public HistorialConsulta historial(UsuarioSesion u, UUID consultaId) {
        UUID bufete = bufete();
        ConsultaFila c = repo.consulta(bufete, consultaId).orElseThrow(ApiException::noEncontrado);
        int max = integraciones.config(c.entidad()).maxIntentos();
        List<IntentoVista> intentos = repo.intentos(bufete, consultaId).stream().map(VerificacionService::intento).toList();
        List<ConsultaVista> anteriores = repo.historial(bufete, c.requisitoId()).stream()
                .filter(a -> !a.id().equals(c.id())).map(a -> ConsultaVistas.aVista(a, max)).toList();
        return new HistorialConsulta(ConsultaVistas.aVista(c, max), intentos, anteriores);
    }

    // ===== VER-07 =====

    @Transactional(readOnly = true)
    public ContratoVista contrato(UsuarioSesion u, UUID expedienteId, UUID requisitoId) {
        Contexto ctx = preparacion.lectura(expedienteId);
        RequisitoVer r = repo.requisito(ctx.bufeteId(), expedienteId, requisitoId).orElseThrow(ApiException::noEncontrado);
        VersionTrabajo v = version(ctx, expedienteId);
        Map<String, Object> datos = leer(v.datosJson());
        Map<String, String> etiquetas = etiquetas(v);
        List<CampoContrato> campos = new ArrayList<>();
        for (String clave : r.parametrosCampos()) {
            String valor = ContratoMinimo.normalizar(datos.get(clave));
            campos.add(new CampoContrato(clave, etiquetas.getOrDefault(clave, clave), valor, valor != null));
        }
        List<String> faltantes = ContratoMinimo.faltantes(r.parametrosCampos(), datos);
        boolean autorizada = autorizaciones.hayVigente(ctx.bufeteId(), r.clienteId(), r.entidad(), LocalDate.now(PANAMA));
        return new ContratoVista(r.requisitoId(), r.codigo(), r.nombre(), r.entidad(), r.verificacionTipo(),
                integraciones.config(r.entidad()).modo(), campos, faltantes, autorizada,
                faltantes.isEmpty() && autorizada && r.aplica(), LEYENDA);
    }

    // ===== VER-05 =====

    public Resultado<ConsultaVista> registrarManual(UsuarioSesion u, UUID expedienteId, Manual m, String clave) {
        String ruta = "POST /expedientes/" + expedienteId + "/verificaciones/manual";
        return idempotencia.ejecutar(u.usuarioId(), clave, ruta, m, ConsultaVista.class, () -> manual(u, expedienteId, m));
    }

    private ConsultaVista manual(UsuarioSesion u, UUID expedienteId, Manual m) {
        Contexto ctx = preparacion.preparacion(u, expedienteId, Permiso.EJECUTAR_COMPROBACION);
        RequisitoVer r = repo.requisito(ctx.bufeteId(), expedienteId, m.requisitoId()).orElseThrow(ApiException::noEncontrado);
        if (r.versionEstado() != EstadoVersion.BORRADOR) {
            throw ApiException.conflicto("VERSION_NO_EDITABLE", "La versión ya fue remitida; no admite nuevas comprobaciones.");
        }
        if (!r.aplica()) {
            throw ApiException.conflicto("REQUISITO_NO_APLICA", "Este requisito no aplica según los datos del formulario.");
        }
        List<ApiException.Campo> errores = new ArrayList<>();
        EstadoConsulta estado = null;
        try {
            estado = EstadoConsulta.valueOf(m.resultado() == null ? "" : m.resultado().trim());
            if (estado != EstadoConsulta.COINCIDE && estado != EstadoConsulta.NO_COINCIDE) {
                errores.add(new ApiException.Campo("resultado", "Use COINCIDE o NO_COINCIDE"));
            }
        } catch (IllegalArgumentException e) {
            errores.add(new ApiException.Campo("resultado", "Use COINCIDE o NO_COINCIDE"));
        }
        String fuente = limpio(m.fuente(), "fuente", 200, errores);
        String referencia = limpio(m.referencia(), "referencia", 200, errores);
        if (!errores.isEmpty()) {
            throw ApiException.invalido("VALIDACION", "Una comprobación manual exige resultado, fuente y referencia.", errores);
        }
        VersionTrabajo v = version(ctx, expedienteId);
        ConfigIntegracion cfg = integraciones.config(r.entidad());
        Map<String, String> params = ContratoMinimo.parametros(r.parametrosCampos(), leer(v.datosJson()));
        UUID id = UUID.randomUUID();
        repo.desvigentar(ctx.bufeteId(), r.requisitoId());
        repo.insertar(new Nueva(id, ctx.bufeteId(), expedienteId, v.versionId(), r.requisitoId(), r.entidad(),
                ContratoMinimo.hash(r.entidad(), r.verificacionTipo(), params), v.datosRevision(), estado,
                estado == EstadoConsulta.COINCIDE, OrigenConsulta.MANUAL, referencia, null,
                LocalDate.now(PANAMA).plusDays(cfg.vigenciaDias()), fuente, u.usuarioId()));
        auditoria.registrarDe(u, Acciones.COMPROBACION_MANUAL_REGISTRADA, OBJ_EXPEDIENTE, expedienteId,
                Map.of("requisito", r.codigo(), "entidad", r.entidad(), "resultado", estado.name()));
        return ConsultaVistas.aVista(repo.vigenteDe(ctx.bufeteId(), r.requisitoId()).orElseThrow(ApiException::noEncontrado),
                cfg.maxIntentos());
    }

    // ===== D07 / HU-085 =====

    /**
     * Tras editar el formulario: toda comprobacion cuyos parametros transmitidos ya no coinciden con los datos actuales
     * pasa a INVALIDADA (se conserva con su estado previo); las que siguen validas acompanan la nueva revision de datos.
     * Devuelve cuantas se invalidaron. La respuesta anterior jamas valida datos modificados.
     */
    public int invalidarPorCambio(UsuarioSesion u, UUID bufeteId, UUID expedienteId) {
        VersionTrabajo v = formularios.versionActual(bufeteId, expedienteId).orElseThrow(ApiException::noEncontrado);
        Map<String, Object> datos = leer(v.datosJson());
        Map<UUID, RequisitoVer> requisitos = new HashMap<>();
        repo.requisitos(bufeteId, expedienteId).forEach(r -> requisitos.put(r.requisitoId(), r));
        List<String> invalidadas = new ArrayList<>();
        for (ConsultaFila c : repo.vigentesDeVersion(bufeteId, v.versionId())) {
            RequisitoVer r = requisitos.get(c.requisitoId());
            if (r == null || c.estado() == EstadoConsulta.INVALIDADA) {
                continue;
            }
            byte[] actual = ContratoMinimo.hash(r.entidad(), r.verificacionTipo(),
                    ContratoMinimo.parametros(r.parametrosCampos(), datos));
            if (!Arrays.equals(actual, c.parametrosHash())) {
                if (repo.invalidar(bufeteId, c.id(), "Cambió un dato transmitido a la entidad; vuelva a comprobar") > 0) {
                    invalidadas.add(r.codigo());
                }
            } else if (c.datosRevision() < v.datosRevision()) {
                repo.sincronizarRevision(bufeteId, c.id(), v.datosRevision());
            }
        }
        if (!invalidadas.isEmpty()) {
            auditoria.registrarDe(u, Acciones.COMPROBACIONES_INVALIDADAS, OBJ_EXPEDIENTE, expedienteId,
                    Map.of("cantidad", invalidadas.size(), "requisitos", invalidadas, "datosRevision", v.datosRevision()));
        }
        return invalidadas.size();
    }

    // ===== para la aprobacion y la subsanacion (F8) =====

    /** Estado de cada requisito de verificacion de la version actual, listo para el preflight de aprobacion. */
    @Transactional(readOnly = true)
    public List<FilaComprobacion> filasComprobaciones(UUID bufeteId, UUID expedienteId) {
        VersionTrabajo v = formularios.versionActual(bufeteId, expedienteId).orElseThrow(ApiException::noEncontrado);
        Map<String, Object> datos = leer(v.datosJson());
        Map<UUID, ConsultaFila> vigentes = new HashMap<>();
        repo.vigentesDeVersion(bufeteId, v.versionId()).forEach(c -> vigentes.put(c.requisitoId(), c));
        List<FilaComprobacion> filas = new ArrayList<>();
        for (RequisitoVer r : repo.requisitos(bufeteId, expedienteId)) {
            ConsultaFila c = vigentes.get(r.requisitoId());
            boolean desactualizada = c != null && !Arrays.equals(c.parametrosHash(), ContratoMinimo.hash(r.entidad(),
                    r.verificacionTipo(), ContratoMinimo.parametros(r.parametrosCampos(), datos)));
            filas.add(new FilaComprobacion(r.requisitoId(), r.codigo(), r.nombre(), r.obligatorio(), r.aplica(),
                    c == null ? null : c.estado().name(), c == null ? null : c.origen().name(),
                    c == null ? null : c.validaHasta(), desactualizada));
        }
        return filas;
    }

    /** Al abrir una subsanacion: copia las comprobaciones COINCIDE vigentes (sin volver a transmitir nada). */
    public int copiarAVersionNueva(UUID bufeteId, UUID versionOrigen, UUID versionNueva, UUID por) {
        return repo.copiarVigentes(bufeteId, versionOrigen, versionNueva, por);
    }

    // ===== internos =====

    private UUID bufete() {
        return autorizacion.bufeteDeSesion();
    }

    private VersionTrabajo version(Contexto ctx, UUID expedienteId) {
        return formularios.versionActual(ctx.bufeteId(), expedienteId).orElseThrow(ApiException::noEncontrado);
    }

    private Map<String, ConfigIntegracion> configs() {
        Map<String, ConfigIntegracion> m = new LinkedHashMap<>();
        integraciones.todas().forEach(c -> m.put(c.entidad(), c));
        return m;
    }

    private Map<String, String> etiquetas(VersionTrabajo v) {
        Map<String, String> m = new HashMap<>();
        for (Seccion s : catalogo.secciones(v.formularioVersionId())) {
            for (Campo c : s.campos()) {
                m.put(c.clave(), c.etiqueta());
            }
        }
        return m;
    }

    /** Motivo por el que NO se puede comprobar ahora (null = se puede). */
    private static String bloqueo(boolean puedeEjecutar, EstadoVersion version, RequisitoVer r, boolean autorizada,
                                  Map<String, Object> datos) {
        if (version != EstadoVersion.BORRADOR) {
            return "VERSION_NO_EDITABLE";
        }
        if (!puedeEjecutar) {
            return "SIN_PERMISO";
        }
        if (!r.aplica()) {
            return "REQUISITO_NO_APLICA";
        }
        if (!autorizada) {
            return "SIN_AUTORIZACION_CONSULTA";
        }
        if (!ContratoMinimo.faltantes(r.parametrosCampos(), datos).isEmpty()) {
            return "CAMPOS_EXIGIDOS_FALTANTES";
        }
        return null;
    }

    private static IntentoVista intento(IntentoFila i) {
        return new IntentoVista(i.numero(), i.correlacion(), i.inicio(), i.fin(),
                java.time.Duration.between(i.inicio(), i.fin()).toMillis(), i.resultadoTecnico(), i.codigoError(), i.simulado());
    }

    private static String limpio(String valor, String campo, int max, List<ApiException.Campo> errores) {
        String t = valor == null ? "" : valor.trim();
        if (t.isEmpty()) {
            errores.add(new ApiException.Campo(campo, "Obligatorio"));
        } else if (t.length() > max) {
            errores.add(new ApiException.Campo(campo, "Máximo " + max + " caracteres"));
        }
        return t;
    }

    Map<String, Object> leer(String json) {
        try {
            return mapper.readValue(json == null || json.isBlank() ? "{}" : json, MAPA);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Datos de formulario ilegibles", e);
        }
    }
}
