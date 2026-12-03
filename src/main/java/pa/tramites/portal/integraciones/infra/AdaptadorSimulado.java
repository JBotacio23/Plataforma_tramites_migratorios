package pa.tramites.portal.integraciones.infra;

import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pa.tramites.portal.integraciones.app.AdaptadorEntidad;
import pa.tramites.portal.integraciones.app.RegistroFicticioRepositorio;
import pa.tramites.portal.integraciones.dominio.ComparadorRegistro;
import pa.tramites.portal.integraciones.dominio.ModoIntegracion;
import pa.tramites.portal.integraciones.dominio.ReglasSimulacion;
import pa.tramites.portal.integraciones.dominio.ReglasSimulacion.Veredicto;
import pa.tramites.portal.integraciones.dominio.RespuestaEntidad;
import pa.tramites.portal.integraciones.dominio.ResultadoTecnico;
import pa.tramites.portal.integraciones.dominio.SolicitudConsulta;

/**
 * Adaptador SIMULADO y determinista de una entidad (TE, CSS o RP): no contacta a nadie. Sus respuestas se rotulan
 * SIMULADO en toda la cadena (consulta, API, UI). No registra los valores transmitidos (solo entidad y correlacion).
 * Si la clave (primer campo del contrato) esta en el registro ficticio, compara contra el; si no, aplica
 * {@link ReglasSimulacion}. Los tokens de falla ({@code TIMEOUT}, {@code ERROR}...) mandan siempre.
 */
public class AdaptadorSimulado implements AdaptadorEntidad {

    private static final Logger LOG = LoggerFactory.getLogger(AdaptadorSimulado.class);

    private final String entidad;
    private final RegistroFicticioRepositorio registro;

    public AdaptadorSimulado(String entidad) {
        this(entidad, null);
    }

    public AdaptadorSimulado(String entidad, RegistroFicticioRepositorio registro) {
        this.entidad = entidad;
        this.registro = registro;
    }

    @Override
    public String entidad() {
        return entidad;
    }

    @Override
    public ModoIntegracion modo() {
        return ModoIntegracion.SIMULADO;
    }

    @Override
    public RespuestaEntidad consultar(SolicitudConsulta s) throws InterruptedException {
        LOG.info("Consulta simulada a {} (correlacion={}, campos={})", entidad, s.correlacion(), s.parametros().size());
        List<String> valores = List.copyOf(s.parametros().values());
        if (valores.stream().anyMatch(x -> x != null && x.toUpperCase(java.util.Locale.ROOT).contains("DEMORA"))) {
            // La entidad responde, pero despues de un rato (la mitad del plazo): sirve para probar respuestas tardias.
            Thread.sleep(Math.max(50L, s.timeoutMs() / 2L));
        }
        Veredicto v = ReglasSimulacion.veredicto(valores);
        String referencia = "SIM-" + entidad + "-" + s.correlacion().toString().substring(0, 8);
        Optional<List<String>> registrado = esFallaSimulada(v) ? Optional.empty() : registrado(s, valores);
        if (registrado.isPresent()) {
            // Registro ficticio guardado: decide la comparacion campo a campo, no la regla por digito.
            v = ComparadorRegistro.comparar(valores.subList(1, valores.size()), registrado.get());
            referencia = "SIM-" + entidad + "-REG-" + s.correlacion().toString().substring(0, 8);
        }
        return switch (v) {
            case COINCIDE -> RespuestaEntidad.ok(Boolean.TRUE, referencia);
            case NO_COINCIDE -> RespuestaEntidad.ok(Boolean.FALSE, referencia);
            case DESCONOCIDO -> RespuestaEntidad.ok(null, referencia);
            case TIMEOUT -> RespuestaEntidad.fallo(ResultadoTecnico.TIMEOUT, "SIMULADO_TIMEOUT");
            case ERROR_RED -> RespuestaEntidad.fallo(ResultadoTecnico.ERROR_RED, "SIMULADO_ERROR_RED");
            case SIN_CONTRATO -> RespuestaEntidad.fallo(ResultadoTecnico.SIN_CONTRATO, "SIMULADO_SIN_CONTRATO");
            case LIMITE -> RespuestaEntidad.fallo(ResultadoTecnico.LIMITE_PROVEEDOR, "SIMULADO_LIMITE");
            case NO_AUTORIZADO -> RespuestaEntidad.fallo(ResultadoTecnico.NO_AUTORIZADO, "SIMULADO_NO_AUTORIZADO");
            case LENTO -> {
                // La entidad tarda el doble del plazo: el servicio la corta por timeout.
                Thread.sleep(Math.max(50L, s.timeoutMs() * 2L));
                yield RespuestaEntidad.ok(Boolean.TRUE, referencia);
            }
        };
    }

    private static boolean esFallaSimulada(Veredicto v) {
        return v != Veredicto.COINCIDE && v != Veredicto.NO_COINCIDE && v != Veredicto.DESCONOCIDO;
    }

    private Optional<List<String>> registrado(SolicitudConsulta s, List<String> valores) {
        if (registro == null || valores.isEmpty()) {
            return Optional.empty();
        }
        return registro.valores(entidad, s.verificacionTipo(), ComparadorRegistro.clave(valores.get(0)));
    }
}
