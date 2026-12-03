package pa.tramites.portal.integraciones.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.access.prepost.PreAuthorize;
import pa.tramites.portal.integraciones.app.IntegracionService;
import pa.tramites.portal.integraciones.dominio.IntegracionVistas.ConfigVista;
import pa.tramites.portal.integraciones.dominio.IntegracionVistas.EstadoConector;
import pa.tramites.portal.integraciones.dominio.IntegracionVistas.ResultadoPrueba;
import pa.tramites.portal.integraciones.dominio.ModoIntegracion;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** VER-06 (cualquier sesion) y VER-08/09/10 (consola del proveedor): conectores con TE, CSS y RP. Sin secretos. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Integraciones")
public class IntegracionController {

    /** Datos editables de un conector (VER-08); {@code secretoRef} es el NOMBRE de la variable de entorno. */
    public record ConfigRequest(ModoIntegracion modo, Integer vigenciaDias, Integer timeoutMs, Integer maxIntentos,
                                Integer limitePorMinuto, String secretoRef) { }

    private final IntegracionService integraciones;
    private final AutorizacionRecurso autorizacion;

    public IntegracionController(IntegracionService integraciones, AutorizacionRecurso autorizacion) {
        this.integraciones = integraciones;
        this.autorizacion = autorizacion;
    }

    @GetMapping("/integraciones/estado")
    @Operation(summary = "VER-06 Estado de los conectores por entidad: SIN CONEXION / SIMULADO / REAL")
    public List<EstadoConector> estado() {
        autorizacion.sesion();
        return integraciones.estado();
    }

    @GetMapping("/proveedor/integraciones")
    @PreAuthorize("@perm.pleno('PUBLICAR_CATALOGO')")
    @Operation(summary = "VER-09 Configuracion de los conectores (sin secretos: solo el nombre de la variable)")
    public List<ConfigVista> configuracion() {
        return integraciones.configuracion();
    }

    @PutMapping("/proveedor/integraciones/{entidad}")
    @PreAuthorize("@perm.pleno('PUBLICAR_CATALOGO')")
    @Operation(summary = "VER-08 Modo, vigencia, timeout, reintentos, limite y nombre de la variable del secreto")
    public ConfigVista actualizar(@PathVariable String entidad, @RequestBody ConfigRequest c) {
        return integraciones.actualizar(autorizacion.sesion(), entidad, new IntegracionService.Actualizacion(c.modo(),
                c.vigenciaDias(), c.timeoutMs(), c.maxIntentos(), c.limitePorMinuto(), c.secretoRef()));
    }

    @PostMapping("/proveedor/integraciones/{entidad}/probar")
    @PreAuthorize("@perm.pleno('PUBLICAR_CATALOGO')")
    @Operation(summary = "VER-10 Prueba de contrato del adaptador: afirmativa, negativa, nula e indisponibilidad")
    public ResultadoPrueba probar(@PathVariable String entidad) {
        return integraciones.probar(autorizacion.sesion(), entidad);
    }
}
