package pa.tramites.portal.clientes.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pa.tramites.portal.clientes.app.CarteraAdminService;
import pa.tramites.portal.clientes.dominio.ClienteAdmin;
import pa.tramites.portal.clientes.dominio.ClienteEstado;
import pa.tramites.portal.comun.Pagina;

/** CLI-14: cartera del bufete minimizada para el administrador (sin pasaporte ni contacto). */
@RestController
@RequestMapping("/api/v1/admin/cartera")
@Validated
@Tag(name = "Clientes")
public class CarteraAdminController {

    private final CarteraAdminService cartera;

    public CarteraAdminController(CarteraAdminService cartera) {
        this.cartera = cartera;
    }

    @GetMapping
    @PreAuthorize("@perm.pleno('ASIGNAR_TITULAR_RESPONSABLE')")
    @Operation(summary = "CLI-14 Distribucion de clientes del bufete: nombre, titular y numero de casos")
    public Pagina<ClienteAdmin> listar(@RequestParam(required = false) @Size(max = 120) String q,
                                       @RequestParam(defaultValue = "TODOS") @Pattern(regexp = "^(ACTIVO|ARCHIVADO|TODOS)$") String estado,
                                       @RequestParam(required = false) UUID titularId,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        ClienteEstado filtro = "TODOS".equals(estado) ? null : ClienteEstado.valueOf(estado);
        return cartera.listar(q, filtro, titularId, page, size);
    }
}
