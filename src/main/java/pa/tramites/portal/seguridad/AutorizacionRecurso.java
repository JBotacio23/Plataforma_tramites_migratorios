package pa.tramites.portal.seguridad;

import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import pa.tramites.portal.comun.ApiException;

/**
 * Unico decisor de acceso a recursos (PLANIFICACION 5.2). Orden de evaluacion: sesion valida, bufete, capacidad del
 * rol (matriz 5.3) y relacion con el cliente/expediente (titular, delegacion vigente, responsable, revisor asignado;
 * SQL {@code fn_nivel_*}, la misma que filtra los listados). Un recurso no visible se responde SIEMPRE como 404
 * uniforme para no revelar la existencia de recursos ajenos (HU-006, HU-062).
 *
 * <p>Los metodos de relacion exigen una transaccion con contexto de bufete (se invocan desde los servicios).
 */
@Component
public class AutorizacionRecurso {

    private final RelacionAcceso relacion;

    public AutorizacionRecurso(RelacionAcceso relacion) {
        this.relacion = relacion;
    }

    /** Identidad de la sesion actual; 401 si no hay sesion valida. */
    public UsuarioSesion sesion() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UsuarioSesion u) {
            return u;
        }
        throw ApiException.noAutenticado("Su sesión no es válida o caducó. Inicie sesión de nuevo.");
    }

    public boolean puede(Permiso permiso) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UsuarioSesion u
                && PermisoMatriz.puede(u.roles(), permiso);
    }

    /** Mejor nivel de la matriz para la sesion actual (N si no hay sesion). */
    public Nivel nivel(Permiso permiso) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UsuarioSesion u) {
            return PermisoMatriz.mejor(u.roles(), permiso);
        }
        return Nivel.N;
    }

    /** Exige la capacidad del rol; 403 PROHIBIDO si el recurso es visible pero la accion no esta permitida. */
    public UsuarioSesion exigir(Permiso permiso) {
        UsuarioSesion u = sesion();
        if (!PermisoMatriz.puede(u.roles(), permiso)) {
            throw ApiException.prohibido("Su rol no permite esta operación.");
        }
        return u;
    }

    /** Bufete de la sesion; 404 uniforme para cuentas sin bufete (proveedor). */
    public UUID bufeteDeSesion() {
        UUID bufete = sesion().bufeteId();
        if (bufete == null) {
            throw ApiException.noEncontrado();
        }
        return bufete;
    }

    /** Devuelve el recurso o 404 uniforme (sin distinguir inexistente de no autorizado). */
    public <T> T visible(Optional<T> recurso) {
        return recurso.orElseThrow(ApiException::noEncontrado);
    }

    /** 404 uniforme si el recurso pertenece a otro bufete (defensa adicional a RLS). */
    public void exigirMismoBufete(UUID bufeteDelRecurso) {
        if (bufeteDelRecurso == null || !bufeteDelRecurso.equals(bufeteDeSesion())) {
            throw ApiException.noEncontrado();
        }
    }

    /** Relacion de la sesion con el cliente; 404 uniforme si no tiene ninguna (o no existe / es de otro bufete). */
    public NivelAcceso nivelCliente(UUID clienteId) {
        bufeteDeSesion();
        return relacion.nivelCliente(clienteId).orElseThrow(ApiException::noEncontrado);
    }

    /** Relacion de la sesion con el expediente; 404 uniforme si no tiene ninguna. */
    public NivelAcceso nivelExpediente(UUID expedienteId) {
        bufeteDeSesion();
        return relacion.nivelExpediente(expedienteId).orElseThrow(ApiException::noEncontrado);
    }

    /** Como {@link #nivelCliente} pero sin lanzar: vacio si no hay relacion (p. ej. para mostrar datos opcionales). */
    public Optional<NivelAcceso> nivelClienteSiExiste(UUID clienteId) {
        return relacion.nivelCliente(clienteId);
    }
}
