package pa.tramites.portal.notificaciones.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.notificaciones.app.NotificacionService;
import pa.tramites.portal.notificaciones.dominio.Contadores;
import pa.tramites.portal.notificaciones.dominio.Notificacion;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/** NOT-01..05: avisos del usuario dentro del portal. Cada usuario solo ve y marca los suyos. */
@RestController
@RequestMapping("/api/v1/notificaciones")
@Tag(name = "Notificaciones")
public class NotificacionController {

    private final NotificacionService servicio;
    private final AutorizacionRecurso autorizacion;
    private final ObjectMapper mapper;

    public NotificacionController(NotificacionService servicio, AutorizacionRecurso autorizacion, ObjectMapper mapper) {
        this.servicio = servicio;
        this.autorizacion = autorizacion;
        this.mapper = mapper;
    }

    @GetMapping
    @Operation(summary = "NOT-01 Avisos del usuario (paginado)")
    public Pagina<Notificacion> listar(@RequestParam(defaultValue = "false") boolean soloNoLeidas,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return servicio.listar(autorizacion.sesion(), soloNoLeidas, page, size);
    }

    @PostMapping("/{id}/leer")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "NOT-02 Marca un aviso como leido")
    public void leer(@PathVariable UUID id) {
        servicio.leer(autorizacion.sesion(), id);
    }

    @PostMapping("/leer-todas")
    @Operation(summary = "NOT-03 Marca todos los avisos como leidos")
    public Map<String, Integer> leerTodas() {
        return Map.of("marcadas", servicio.leerTodas(autorizacion.sesion()));
    }

    @GetMapping("/contadores")
    @Operation(summary = "NOT-04 No leidas, vencidos y en revision (calculados con permisos)")
    public Contadores contadores() {
        return servicio.contadores(autorizacion.sesion());
    }

    /**
     * NOT-05: SSE opcional. Entrega un evento {@code contadores} y cierra; el navegador (EventSource) reconecta tras
     * {@code retry} ms, de modo que equivale a un polling barato sin hilos ni conexiones largas en el servidor.
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "NOT-05 Flujo SSE de contadores (reconexion automatica; alternativa: sondear NOT-04)")
    public ResponseEntity<String> stream() throws JsonProcessingException {
        Contadores c = servicio.contadores(autorizacion.sesion());
        String cuerpo = "retry: 30000\nevent: contadores\ndata: " + mapper.writeValueAsString(c) + "\n\n";
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).header("Cache-Control", "no-store").body(cuerpo);
    }
}
