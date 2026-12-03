package pa.tramites.portal.integraciones.app;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Limitador por entidad (HU-091), Bucket4j en memoria: respeta el limite por minuto del proveedor configurado en
 * {@code integracion_config.limite_por_minuto}. Si se excede, la comprobacion se rechaza como LIMITE_PROVEEDOR
 * (recuperable: se informa en cuanto puede reintentarse) sin llamar a la entidad.
 */
@Component
public class LimitadorProveedor {

    private record Cubeta(int limite, Bucket bucket) { }

    private final Map<String, Cubeta> cubetas = new ConcurrentHashMap<>();

    /** Intenta consumir un permiso; devuelve 0 si se puede llamar o los segundos que faltan para el siguiente. */
    public long intentar(String entidad, int limitePorMinuto) {
        Cubeta c = cubetas.compute(entidad, (k, actual) -> actual != null && actual.limite() == limitePorMinuto
                ? actual : new Cubeta(limitePorMinuto, nueva(limitePorMinuto)));
        ConsumptionProbe sonda = c.bucket().tryConsumeAndReturnRemaining(1);
        if (sonda.isConsumed()) {
            return 0;
        }
        return Math.max(1, Duration.ofNanos(sonda.getNanosToWaitForRefill()).toSeconds() + 1);
    }

    /** Vacia las cubetas (cambio de configuracion en pruebas). */
    public void reiniciar() {
        cubetas.clear();
    }

    private static Bucket nueva(int limitePorMinuto) {
        return Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(limitePorMinuto)
                        .refillIntervally(limitePorMinuto, Duration.ofMinutes(1)).build())
                .build();
    }
}
