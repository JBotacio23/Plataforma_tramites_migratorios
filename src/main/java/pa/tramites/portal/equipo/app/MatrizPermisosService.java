package pa.tramites.portal.equipo.app;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import pa.tramites.portal.seguridad.Nivel;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.PermisoMatriz;
import pa.tramites.portal.seguridad.Rol;

/** EQP-13 (HU-113): publica la matriz rol x operacion que el codigo aplica (sin rol "socio"). */
@Service
public class MatrizPermisosService {

    /** Una fila de la matriz con el nivel de cada rol. */
    public record Operacion(int orden, String permiso, String operacion, Map<String, String> niveles) { }

    /** Matriz completa y leyenda de niveles. */
    public record Matriz(List<String> roles, Map<String, String> leyenda, List<Operacion> operaciones) { }

    public Matriz matriz() {
        List<String> roles = Arrays.stream(PermisoMatriz.ROLES).map(Rol::name).toList();
        Map<String, String> leyenda = new LinkedHashMap<>();
        for (Nivel n : Nivel.values()) {
            leyenda.put(n.name(), n.etiqueta());
        }
        List<Operacion> operaciones = Arrays.stream(Permiso.values()).map(p -> {
            Map<String, String> niveles = new LinkedHashMap<>();
            for (Rol r : PermisoMatriz.ROLES) {
                niveles.put(r.name(), PermisoMatriz.nivel(r, p).name());
            }
            return new Operacion(p.fila(), p.name(), p.operacion(), niveles);
        }).toList();
        return new Matriz(roles, leyenda, operaciones);
    }
}
