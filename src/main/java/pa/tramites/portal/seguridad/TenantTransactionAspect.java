package pa.tramites.portal.seguridad;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * HU-110/114: al comenzar cada transaccion vuelca el contexto del hilo a la BD con {@code set_config(..., true)}
 * (alcance de transaccion: no se filtra entre conexiones del pool). Corre DENTRO de la transaccion
 * (orden mas bajo que el consejo transaccional, ver {@code AplicacionConfig}).
 */
@Aspect
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class TenantTransactionAspect {

    private static final String SQL_CONTEXTO =
            "select set_config('app.bufete_id', :bufete, true), set_config('app.usuario_id', :usuario, true), "
                    + "set_config('app.rol', :rol, true)";

    private final JdbcClient jdbc;

    public TenantTransactionAspect(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Around("@within(org.springframework.transaction.annotation.Transactional)"
            + " || @annotation(org.springframework.transaction.annotation.Transactional)")
    public Object aplicarContexto(ProceedingJoinPoint punto) throws Throwable {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            volcarContexto();
        }
        return punto.proceed();
    }

    /** Vuelca el contexto actual del hilo a la transaccion en curso. */
    public void volcarContexto() {
        ContextoSesion.Contexto c = ContextoSesion.actual();
        jdbc.sql(SQL_CONTEXTO)
                .param("bufete", c.bufeteId() == null ? "" : c.bufeteId().toString())
                .param("usuario", c.usuarioId() == null ? "" : c.usuarioId().toString())
                .param("rol", c.rol() == null ? "" : c.rol())
                .query((rs, n) -> 1)
                .list();
    }
}
