package pa.tramites.portal.integraciones.app;

import jakarta.annotation.PreDestroy;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Ejecuta las llamadas a entidades externas FUERA de toda transaccion y con un plazo maximo (HU-087). Hilos virtuales:
 * la espera no retiene hilos de plataforma ni conexiones de BD. Propaga la correlacion de los logs (HU-089).
 */
@Component
public class EjecutorLlamadas {

    /** Resultado de una llamada acotada: el valor, o el motivo por el que no llego. */
    public record Salida<T>(T valor, boolean agotoPlazo, Throwable error) { }

    private final ExecutorService ejecutor = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("integracion-", 0).factory());

    /** Ejecuta {@code tarea}; si tarda mas de {@code timeoutMs} la interrumpe y devuelve {@code agotoPlazo}. */
    public <T> Salida<T> conPlazo(Callable<T> tarea, long timeoutMs) {
        Map<String, String> mdc = MDC.getCopyOfContextMap();
        Future<T> futuro = ejecutor.submit(() -> {
            if (mdc != null) {
                MDC.setContextMap(mdc);
            }
            try {
                return tarea.call();
            } finally {
                MDC.clear();
            }
        });
        try {
            return new Salida<>(futuro.get(timeoutMs, TimeUnit.MILLISECONDS), false, null);
        } catch (TimeoutException e) {
            futuro.cancel(true);
            return new Salida<>(null, true, null);
        } catch (InterruptedException e) {
            futuro.cancel(true);
            Thread.currentThread().interrupt();
            return new Salida<>(null, false, e);
        } catch (ExecutionException e) {
            return new Salida<>(null, false, e.getCause() == null ? e : e.getCause());
        }
    }

    @PreDestroy
    void cerrar() {
        ejecutor.shutdownNow();
    }
}
