package pa.tramites.portal.seguridad;

import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ejecuta trabajo en una transaccion con un contexto EXPLICITO (flujos sin sesion: aceptar invitacion, restablecer
 * clave, semilla, alta de bufete por el proveedor). El bufete siempre proviene de datos validados en el servidor
 * (token de invitacion, cuenta del proveedor), nunca de parametros del cliente.
 */
@Component
public class EjecutorTenant {

    private final TransactionTemplate tx;
    private final TenantTransactionAspect aspecto;

    public EjecutorTenant(TransactionTemplate tx, TenantTransactionAspect aspecto) {
        this.tx = tx;
        this.aspecto = aspecto;
    }

    /** Contexto de un miembro/bufete concreto. */
    public <T> T enBufete(UUID bufeteId, UUID usuarioId, Supplier<T> trabajo) {
        return ejecutar(new ContextoSesion.Contexto(bufeteId, usuarioId, "MIEMBRO"), trabajo);
    }

    /** Contexto del proveedor (sin bufete). */
    public <T> T comoProveedor(UUID proveedorId, Supplier<T> trabajo) {
        return ejecutar(new ContextoSesion.Contexto(null, proveedorId, Rol.PROVEEDOR.name()), trabajo);
    }

    /** Contexto del proveedor actuando dentro de un bufete concreto (p. ej., invitacion del administrador inicial). */
    public <T> T comoProveedorEnBufete(UUID proveedorId, UUID bufeteId, Supplier<T> trabajo) {
        return ejecutar(new ContextoSesion.Contexto(bufeteId, proveedorId, Rol.PROVEEDOR.name()), trabajo);
    }

    private <T> T ejecutar(ContextoSesion.Contexto contexto, Supplier<T> trabajo) {
        return ContextoSesion.como(contexto, () -> tx.execute(estado -> {
            aspecto.volcarContexto();
            return trabajo.get();
        }));
    }
}
