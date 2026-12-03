package pa.tramites.portal.clientes.app;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.clientes.dominio.ClienteAdmin;
import pa.tramites.portal.clientes.dominio.ClienteEstado;
import pa.tramites.portal.clientes.dominio.NormalizadorIdentidad;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/**
 * Cartera del bufete para el administrador (CLI-14, HU-017): distribucion de clientes con datos MINIMIZADOS (nombre,
 * titular, numero de casos). El administrador no accede por rol (G-16): nunca pasaporte, RUEX ni contacto.
 */
@Service
@Transactional(readOnly = true)
public class CarteraAdminService {

    private final ClienteRepositorio clientes;
    private final AutorizacionRecurso autorizacion;

    public CarteraAdminService(ClienteRepositorio clientes, AutorizacionRecurso autorizacion) {
        this.clientes = clientes;
        this.autorizacion = autorizacion;
    }

    public Pagina<ClienteAdmin> listar(String q, ClienteEstado estado, UUID titularId, int pagina, int tamano) {
        UUID bufete = autorizacion.bufeteDeSesion();
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        var filtro = new ClienteRepositorio.Filtro(List.of(NormalizadorIdentidad.tokens(q)), null, estado, titularId);
        return new Pagina<>(clientes.carteraAdmin(bufete, filtro, p, t), p, t, clientes.contarCarteraAdmin(bufete, filtro));
    }

    /** Clientes de los que un integrante es titular (EQP-14). */
    public List<ClienteAdmin> clientesDeTitular(UUID bufeteId, UUID miembroId) {
        return clientes.clientesDeTitular(bufeteId, miembroId);
    }
}
