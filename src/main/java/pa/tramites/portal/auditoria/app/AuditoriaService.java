package pa.tramites.portal.auditoria.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.auditoria.dominio.ActorTipo;
import pa.tramites.portal.auditoria.dominio.EventoAuditoria;
import pa.tramites.portal.comun.ContextoPeticion;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Registro y consulta de auditoria. Toda escritura pasa por {@code portal.registrar_auditoria} (hash encadenado por
 * bufete). El detalle se sanea ademas en BD: se descartan claves como clave/token/pasaporte (HU-118, HU-127).
 */
@Service
public class AuditoriaService {

    public static final String ACTOR_MIEMBRO = ActorTipo.MIEMBRO.name();
    public static final String ACTOR_PROVEEDOR = ActorTipo.PROVEEDOR.name();
    public static final String ACTOR_SISTEMA = ActorTipo.SISTEMA.name();

    private final AuditoriaRepositorio repo;
    private final ObjectMapper mapper;

    public AuditoriaService(AuditoriaRepositorio repo, ObjectMapper mapper) {
        this.repo = repo;
        this.mapper = mapper;
    }

    /** Registra un evento dentro de la transaccion en curso (o en una propia si no hay). */
    @Transactional
    public void registrar(UUID bufeteId, String actorTipo, UUID actorId, String accion, String objetoTipo,
                          UUID objetoId, Map<String, Object> detalle) {
        repo.insertar(bufeteId, actorTipo, actorId, accion, objetoTipo, objetoId, json(detalle),
                ContextoPeticion.ip(), ContextoPeticion.correlacion());
    }

    /** Evento del usuario autenticado. */
    @Transactional
    public void registrarDe(UsuarioSesion u, String accion, String objetoTipo, UUID objetoId,
                            Map<String, Object> detalle) {
        registrar(u.bufeteId(), u.proveedor() ? ACTOR_PROVEEDOR : ACTOR_MIEMBRO, u.usuarioId(), accion, objetoTipo,
                objetoId, detalle);
    }

    /** Evento en una transaccion independiente (sobrevive aunque la peticion falle y haga rollback). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarIndependiente(UUID bufeteId, String actorTipo, UUID actorId, String accion,
                                       String objetoTipo, UUID objetoId, Map<String, Object> detalle) {
        repo.insertar(bufeteId, actorTipo, actorId, accion, objetoTipo, objetoId, json(detalle),
                ContextoPeticion.ip(), ContextoPeticion.correlacion());
    }

    /** Acceso denegado (403): metodo y ruta, sin cuerpo de la peticion. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarDenegacion(UUID bufeteId, boolean proveedor, UUID usuarioId, String metodo, String ruta) {
        repo.insertar(bufeteId, proveedor ? ACTOR_PROVEEDOR : ACTOR_MIEMBRO, usuarioId, Acciones.ACCESO_DENEGADO,
                null, null, json(Map.of("metodo", metodo, "ruta", ruta)), ContextoPeticion.ip(),
                ContextoPeticion.correlacion());
    }

    @Transactional(readOnly = true)
    public Pagina<EventoAuditoria> listar(AuditoriaRepositorio.Filtro filtro, int pagina, int tamano) {
        return repo.listar(filtro, Pagina.pagina(pagina), Pagina.tamano(tamano));
    }

    /** Resultado de verificar la cadena de hash de un bufete. */
    public record Verificacion(boolean valida, Long primeraRuptura, long eventos) { }

    @Transactional(readOnly = true)
    public Verificacion verificarCadena(UUID bufeteId) {
        Long ruptura = repo.primeraRuptura(bufeteId);
        return new Verificacion(ruptura == null, ruptura, repo.contar(bufeteId));
    }

    private String json(Map<String, Object> detalle) {
        try {
            return mapper.writeValueAsString(detalle == null ? Map.of() : detalle);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Detalle de auditoria no serializable", e);
        }
    }
}
