package pa.tramites.portal.verificaciones.app;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.IdempotenciaService;
import pa.tramites.portal.comun.IdempotenciaService.Resultado;
import pa.tramites.portal.integraciones.app.EjecutorLlamadas;
import pa.tramites.portal.integraciones.app.EjecutorLlamadas.Salida;
import pa.tramites.portal.integraciones.dominio.ModoIntegracion;
import pa.tramites.portal.integraciones.dominio.RespuestaEntidad;
import pa.tramites.portal.integraciones.dominio.ResultadoTecnico;
import pa.tramites.portal.integraciones.dominio.SolicitudConsulta;
import pa.tramites.portal.seguridad.UsuarioSesion;
import pa.tramites.portal.verificaciones.app.VerificacionTx.Preparado;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.ConsultaVista;

/**
 * Ejecuta una comprobacion contra la entidad (VER-01 y VER-04; HU-073..078, 087..089, 091). Orquesta TRES pasos y
 * este servicio NO es transaccional: (1) transaccion corta que valida, reserva la idempotencia y crea la consulta
 * PENDIENTE; (2) llamada al adaptador FUERA de transaccion y con timeout (no hay conexion ni bloqueo de BD retenidos);
 * (3) transaccion corta que registra el intento y aplica el resultado si los datos no cambiaron (D07). Se transmiten
 * SOLO los campos minimos del contrato. D06: un fallo tecnico jamas se convierte en "No coincide".
 */
@Service
public class AplicarVerificacionService {

    private static final Logger LOG = LoggerFactory.getLogger(AplicarVerificacionService.class);

    private final VerificacionTx tx;
    private final EjecutorLlamadas ejecutor;
    private final IdempotenciaService idempotencia;

    public AplicarVerificacionService(VerificacionTx tx, EjecutorLlamadas ejecutor, IdempotenciaService idempotencia) {
        this.tx = tx;
        this.ejecutor = ejecutor;
        this.idempotencia = idempotencia;
    }

    /** VER-01: comprobacion nueva del requisito. */
    public Resultado<ConsultaVista> comprobar(UsuarioSesion u, UUID expedienteId, UUID requisitoId, String clave) {
        Preparado p = tx.prepararNueva(u, expedienteId, requisitoId, clave);
        return p.repetida() != null ? new Resultado<>(p.repetida(), true) : new Resultado<>(ejecutar(u, p), false);
    }

    /** VER-04: reintento acotado de una comprobacion Desconocida o Sin conexion (no duplica la consulta). */
    public Resultado<ConsultaVista> reintentar(UsuarioSesion u, UUID consultaId, String clave) {
        Preparado p = tx.prepararReintento(u, consultaId, clave);
        return p.repetida() != null ? new Resultado<>(p.repetida(), true) : new Resultado<>(ejecutar(u, p), false);
    }

    private ConsultaVista ejecutar(UsuarioSesion u, Preparado p) {
        OffsetDateTime inicio = OffsetDateTime.now();
        try {
            RespuestaEntidad respuesta = llamar(p);
            boolean limitado = respuesta.tecnico() == ResultadoTecnico.LIMITE_PROVEEDOR && p.limiteEsperaSegundos() > 0;
            ConsultaVista vista = tx.aplicar(u, p, respuesta, inicio, OffsetDateTime.now(), !limitado);
            if (limitado) {
                // El intento queda registrado; la clave se libera para reintentar cuando el proveedor lo permita.
                idempotencia.liberar(u.usuarioId(), p.clave());
                throw ApiException.demasiadasSolicitudes("LIMITE_PROVEEDOR",
                        "Se alcanzó el límite de consultas por minuto de la entidad; reintente en unos segundos.",
                        p.limiteEsperaSegundos()).con("consultaId", vista.id().toString()).con("entidad", p.entidad());
            }
            return vista;
        } catch (RuntimeException e) {
            idempotencia.liberar(u.usuarioId(), p.clave());
            throw e;
        }
    }

    /** Llama al adaptador (o simula la falta de conexion) con el plazo configurado; nunca lanza por un fallo tecnico. */
    private RespuestaEntidad llamar(Preparado p) {
        if (p.limiteEsperaSegundos() > 0) {
            return RespuestaEntidad.fallo(ResultadoTecnico.LIMITE_PROVEEDOR, "LIMITE_PROVEEDOR");
        }
        if (p.config().modo() == ModoIntegracion.SIN_CONEXION || p.adaptador() == null) {
            return RespuestaEntidad.fallo(ResultadoTecnico.ERROR_RED, "MODO_SIN_CONEXION");
        }
        SolicitudConsulta solicitud = new SolicitudConsulta(p.entidad(), p.verificacionTipo(), p.parametros(),
                p.correlacion(), p.config().timeoutMs());
        Salida<RespuestaEntidad> salida = ejecutor.conPlazo(() -> p.adaptador().consultar(solicitud), p.config().timeoutMs());
        if (salida.agotoPlazo()) {
            LOG.warn("La entidad {} no respondió a tiempo (correlacion={})", p.entidad(), p.correlacion());
            return RespuestaEntidad.fallo(ResultadoTecnico.TIMEOUT, "TIMEOUT");
        }
        if (salida.error() != null || salida.valor() == null) {
            LOG.warn("Falla del adaptador de {} (correlacion={}): {}", p.entidad(), p.correlacion(),
                    salida.error() == null ? "sin respuesta" : salida.error().getClass().getSimpleName());
            return RespuestaEntidad.fallo(ResultadoTecnico.ERROR_RED, "ERROR_ADAPTADOR");
        }
        return salida.valor();
    }
}
