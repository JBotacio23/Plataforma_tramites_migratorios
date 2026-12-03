package pa.tramites.portal.integraciones.app;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.integraciones.app.EjecutorLlamadas.Salida;
import pa.tramites.portal.integraciones.dominio.ClaseRespuesta;
import pa.tramites.portal.integraciones.dominio.ConfigIntegracion;
import pa.tramites.portal.integraciones.dominio.IntegracionVistas.CasoPrueba;
import pa.tramites.portal.integraciones.dominio.IntegracionVistas.ConfigVista;
import pa.tramites.portal.integraciones.dominio.IntegracionVistas.EstadoConector;
import pa.tramites.portal.integraciones.dominio.IntegracionVistas.ResultadoPrueba;
import pa.tramites.portal.integraciones.dominio.ModoIntegracion;
import pa.tramites.portal.integraciones.dominio.RespuestaEntidad;
import pa.tramites.portal.integraciones.dominio.ResultadoTecnico;
import pa.tramites.portal.integraciones.dominio.SolicitudConsulta;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Conectores con TE / CSS / RP (VER-06, 08, 09, 10; HU-081, 082, 086..088, 090, 091, 172..174). La configuracion es
 * global del producto (catalogo) y solo la modifica el proveedor. Los secretos se referencian por NOMBRE de variable de
 * entorno: nunca se guardan ni se devuelven.
 */
@Service
@Transactional
public class IntegracionService {

    private static final Pattern NOMBRE_VARIABLE = Pattern.compile("^[A-Z][A-Z0-9_]{2,63}$");
    private static final String OBJ = "INTEGRACION";

    /** Datos editables de un conector (VER-08). */
    public record Actualizacion(ModoIntegracion modo, Integer vigenciaDias, Integer timeoutMs, Integer maxIntentos,
                                Integer limitePorMinuto, String secretoRef) { }

    private final IntegracionRepositorio repo;
    private final List<AdaptadorEntidad> adaptadores;
    private final EjecutorLlamadas ejecutor;
    private final LimitadorProveedor limitador;
    private final AuditoriaService auditoria;
    private final Environment entorno;

    public IntegracionService(IntegracionRepositorio repo, List<AdaptadorEntidad> adaptadores, EjecutorLlamadas ejecutor,
                              LimitadorProveedor limitador, AuditoriaService auditoria, Environment entorno) {
        this.repo = repo;
        this.adaptadores = adaptadores;
        this.ejecutor = ejecutor;
        this.limitador = limitador;
        this.auditoria = auditoria;
        this.entorno = entorno;
    }

    // ===== VER-06 =====

    @Transactional(readOnly = true)
    public List<EstadoConector> estado() {
        Map<String, String> nombres = repo.nombres();
        return repo.todas().stream().map(c -> new EstadoConector(c.entidad(), nombres.get(c.entidad()), c.modo(),
                etiqueta(c.modo()), c.modo() == ModoIntegracion.SIMULADO, c.modo() == ModoIntegracion.SIN_CONEXION,
                c.vigenciaDias())).toList();
    }

    // ===== VER-09 =====

    @Transactional(readOnly = true)
    public List<ConfigVista> configuracion() {
        Map<String, String> nombres = repo.nombres();
        return repo.todas().stream().map(c -> vista(c, nombres)).toList();
    }

    // ===== VER-08 =====

    public ConfigVista actualizar(UsuarioSesion u, String entidad, Actualizacion a) {
        String codigo = entidad == null ? "" : entidad.trim().toUpperCase(java.util.Locale.ROOT);
        ConfigIntegracion actual = repo.config(codigo).orElseThrow(ApiException::noEncontrado);
        List<ApiException.Campo> errores = new ArrayList<>();
        requerir(a.modo() != null, "modo", "Obligatorio", errores);
        rango(a.vigenciaDias(), 1, 365, "vigenciaDias", errores);
        rango(a.timeoutMs(), 100, 60_000, "timeoutMs", errores);
        rango(a.maxIntentos(), 1, 5, "maxIntentos", errores);
        rango(a.limitePorMinuto(), 1, 10_000, "limitePorMinuto", errores);
        // null = conservar el nombre actual; cadena vacia = quitarlo.
        String ref = a.secretoRef() == null ? actual.secretoRef() : a.secretoRef().isBlank() ? null : a.secretoRef().trim();
        if (ref != null && !NOMBRE_VARIABLE.matcher(ref).matches()) {
            errores.add(new ApiException.Campo("secretoRef",
                    "Indique el NOMBRE de la variable de entorno (MAYÚSCULAS, dígitos y guion bajo), nunca el secreto"));
        }
        if (!errores.isEmpty()) {
            throw ApiException.invalido("VALIDACION", "Revise los campos indicados.", errores);
        }
        repo.actualizar(codigo, a.modo(), a.vigenciaDias(), a.timeoutMs(), a.maxIntentos(), a.limitePorMinuto(), ref,
                u.usuarioId());
        limitador.reiniciar();
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("entidad", codigo);
        detalle.put("modoAnterior", actual.modo().name());
        detalle.put("modoNuevo", a.modo().name());
        detalle.put("secretoRefCambio", !java.util.Objects.equals(actual.secretoRef(), ref));
        auditoria.registrarDe(u, Acciones.INTEGRACION_ACTUALIZADA, OBJ, null, detalle);
        return vista(repo.config(codigo).orElseThrow(ApiException::noEncontrado), repo.nombres());
    }

    // ===== VER-10 =====

    /**
     * Prueba de aceptacion del adaptador: positiva, negativa, respuesta nula e indisponibilidad con valores sinteticos.
     * No transmite datos reales ni crea consultas; solo demuestra que el mapeo D06 se respeta.
     */
    public ResultadoPrueba probar(UsuarioSesion u, String entidad) {
        String codigo = entidad == null ? "" : entidad.trim().toUpperCase(java.util.Locale.ROOT);
        ConfigIntegracion c = repo.config(codigo).orElseThrow(ApiException::noEncontrado);
        ResultadoPrueba r;
        if (c.modo() == ModoIntegracion.SIN_CONEXION) {
            r = new ResultadoPrueba(codigo, c.modo(), false, false,
                    "El conector está en modo SIN_CONEXION: no se contacta a la entidad. Cambie el modo para probarlo.", List.of());
        } else {
            AdaptadorEntidad adaptador = adaptador(codigo, c.modo());
            List<CasoPrueba> casos = List.of(
                    caso(adaptador, c, "Respuesta afirmativa", "PRUEBA-2", ClaseRespuesta.COINCIDE),
                    caso(adaptador, c, "Respuesta negativa", "PRUEBA-1", ClaseRespuesta.NO_COINCIDE),
                    caso(adaptador, c, "Respuesta nula", "PRUEBA-0", ClaseRespuesta.DESCONOCIDO),
                    caso(adaptador, c, "Entidad no disponible", "PRUEBA-ERROR", ClaseRespuesta.SIN_CONEXION));
            boolean aprobada = casos.stream().allMatch(CasoPrueba::correcto);
            String nota = c.modo() == ModoIntegracion.REAL
                    ? "El conector real aún no está implementado: devuelve «sin contrato» (Desconocido), nunca una respuesta inventada."
                    : "Prueba con valores sintéticos y adaptador SIMULADO; no se transmitió ningún dato real.";
            r = new ResultadoPrueba(codigo, c.modo(), true, aprobada, nota, casos);
        }
        auditoria.registrarDe(u, Acciones.INTEGRACION_PROBADA, OBJ, null,
                Map.of("entidad", codigo, "modo", c.modo().name(), "aprobada", r.aprobada()));
        return r;
    }

    // ===== usados por las verificaciones =====

    @Transactional(readOnly = true)
    public List<ConfigIntegracion> todas() {
        return repo.todas();
    }

    @Transactional(readOnly = true)
    public ConfigIntegracion config(String entidad) {
        return repo.config(entidad).orElseThrow(() -> ApiException.invalido("ENTIDAD_INVALIDA",
                "La entidad externa no está configurada."));
    }

    /** Adaptador de la entidad para el modo (SIMULADO o REAL). */
    public AdaptadorEntidad adaptador(String entidad, ModoIntegracion modo) {
        return adaptadores.stream().filter(a -> a.entidad().equals(entidad) && a.modo() == modo).findFirst()
                .orElseThrow(() -> new IllegalStateException("Sin adaptador " + modo + " para " + entidad));
    }

    // ===== internos =====

    private CasoPrueba caso(AdaptadorEntidad adaptador, ConfigIntegracion c, String nombre, String valor,
                            ClaseRespuesta esperado) {
        SolicitudConsulta s = new SolicitudConsulta(c.entidad(), "PRUEBA", new LinkedHashMap<>(Map.of("valor", valor)),
                UUID.randomUUID(), c.timeoutMs());
        Salida<RespuestaEntidad> salida = ejecutor.conPlazo(() -> adaptador.consultar(s), c.timeoutMs());
        RespuestaEntidad respuesta = salida.valor();
        if (salida.agotoPlazo()) {
            respuesta = RespuestaEntidad.fallo(ResultadoTecnico.TIMEOUT, "TIMEOUT");
        } else if (salida.error() != null) {
            respuesta = RespuestaEntidad.fallo(ResultadoTecnico.ERROR_RED, "ERROR_ADAPTADOR");
        }
        ClaseRespuesta obtenido = ClaseRespuesta.de(respuesta);
        // En modo REAL (sin contrato) solo la indisponibilidad puede ser "correcta"; nunca se finge una respuesta.
        return new CasoPrueba(nombre, esperado, obtenido, respuesta.tecnico().name(), obtenido == esperado);
    }

    private ConfigVista vista(ConfigIntegracion c, Map<String, String> nombres) {
        boolean configurado = c.secretoRef() != null && entorno.getProperty(c.secretoRef()) != null
                && !entorno.getProperty(c.secretoRef()).isBlank();
        return new ConfigVista(c.entidad(), nombres.get(c.entidad()), c.modo(), c.vigenciaDias(), c.timeoutMs(),
                c.maxIntentos(), c.limitePorMinuto(), c.secretoRef(), configurado, c.actualizadoEn());
    }

    private static String etiqueta(ModoIntegracion modo) {
        return switch (modo) {
            case SIN_CONEXION -> "SIN CONEXIÓN";
            case SIMULADO -> "SIMULADO";
            case REAL -> "REAL";
        };
    }

    private static void requerir(boolean cumple, String campo, String mensaje, List<ApiException.Campo> errores) {
        if (!cumple) {
            errores.add(new ApiException.Campo(campo, mensaje));
        }
    }

    private static void rango(Integer valor, int min, int max, String campo, List<ApiException.Campo> errores) {
        if (valor == null || valor < min || valor > max) {
            errores.add(new ApiException.Campo(campo, "Debe estar entre " + min + " y " + max));
        }
    }
}
