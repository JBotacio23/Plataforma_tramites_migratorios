package pa.tramites.portal.auth.app;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pa.tramites.portal.bufete.app.BufeteService;
import pa.tramites.portal.config.AppProperties;
import pa.tramites.portal.seguridad.EjecutorTenant;
import pa.tramites.portal.seguridad.Nivel;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.PermisoMatriz;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/** AUT-04: contexto de la sesion para la UI (usuario, bufete, roles, permisos y tiempos de caducidad). */
@Service
public class SesionActualService {

    /** Bufete visible en la sesion. */
    public record BufeteInfo(UUID id, String razonSocial, String modo, String tipoOrganizacion) { }

    /**
     * Contexto de sesion. {@code permisos} mapea cada operacion al mejor nivel del usuario (P/C/A/R; las N se omiten).
     * {@code licencia} se agrega en F9 y hoy no se envia.
     */
    public record Actual(UUID usuarioId, String tipo, String email, String nombre, BufeteInfo bufete, List<Rol> roles,
                         Map<String, String> permisos, long inactividadSegundos, OffsetDateTime absolutaEn) { }

    private final BufeteService bufetes;
    private final AppProperties props;
    private final EjecutorTenant ejecutor;

    public SesionActualService(BufeteService bufetes, AppProperties props, EjecutorTenant ejecutor) {
        this.ejecutor = ejecutor;
        this.bufetes = bufetes;
        this.props = props;
    }

    public Actual de(UsuarioSesion u, long creadaEnMs, long inactividadSegundos) {
        BufeteInfo bufete = null;
        if (u.bufeteId() != null) {
            // Explicito: en el login aun no hay contexto de bufete en el hilo.
            var b = ejecutor.enBufete(u.bufeteId(), u.usuarioId(), () -> bufetes.obtener(u));
            bufete = new BufeteInfo(b.id(), b.razonSocial(), b.modo(), b.tipoOrganizacion());
        }
        Map<String, String> permisos = new LinkedHashMap<>();
        for (Permiso p : Permiso.values()) {
            Nivel n = PermisoMatriz.mejor(u.roles(), p);
            if (n != Nivel.N) {
                permisos.put(p.name(), n.name());
            }
        }
        OffsetDateTime absoluta = OffsetDateTime.ofInstant(
                Instant.ofEpochMilli(creadaEnMs).plus(Duration.ofHours(props.sesion().absolutaHoras())), ZoneOffset.UTC);
        List<Rol> roles = Arrays.stream(Rol.values()).filter(u.roles()::contains).toList();
        return new Actual(u.usuarioId(), u.proveedor() ? "PROVEEDOR" : "MIEMBRO", u.email(), u.nombre(), bufete, roles,
                permisos, inactividadSegundos, absoluta);
    }
}
