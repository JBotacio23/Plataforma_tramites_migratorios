package pa.tramites.portal.reportes.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Calculos puros de las metricas (sin BD). Nunca devuelven un numero cuando la muestra no lo sostiene. */
public final class ReglasMetricas {

    private ReglasMetricas() { }

    /** Mediana con dos decimales; nula si la lista esta vacia. */
    public static BigDecimal mediana(List<Long> valores) {
        if (valores == null || valores.isEmpty()) {
            return null;
        }
        List<Long> v = new ArrayList<>(valores);
        Collections.sort(v);
        int n = v.size();
        BigDecimal m = n % 2 == 1
                ? BigDecimal.valueOf(v.get(n / 2))
                : BigDecimal.valueOf(v.get(n / 2 - 1) + v.get(n / 2)).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
        return m.setScale(2, RoundingMode.HALF_UP);
    }

    /** True si la muestra alcanza el minimo configurado. */
    public static boolean suficiente(int muestra, int minimo) {
        return muestra > 0 && muestra >= Math.max(minimo, 1);
    }

    /** Variacion porcentual de {@code actual} respecto de {@code base}; nula si no es calculable. */
    public static BigDecimal variacion(BigDecimal base, BigDecimal actual) {
        if (base == null || actual == null || base.signum() == 0) {
            return null;
        }
        return actual.subtract(base).multiply(BigDecimal.valueOf(100)).divide(base, 1, RoundingMode.HALF_UP);
    }
}
