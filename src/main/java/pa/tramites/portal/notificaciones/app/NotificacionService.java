package pa.tramites.portal.notificaciones.app;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.notificaciones.dominio.Aviso;
import pa.tramites.portal.notificaciones.dominio.Contadores;
import pa.tramites.portal.notificaciones.dominio.Notificacion;
import pa.tramites.portal.seguridad.UsuarioSesion;

/** Avisos dentro del portal (NOT-01..05, HU-030, HU-130). Cada usuario ve y marca SOLO los suyos. */
@Service
@Transactional
public class NotificacionService {

    private final NotificacionRepositorio repo;

    public NotificacionService(NotificacionRepositorio repo) {
        this.repo = repo;
    }

    /** Crea un aviso para otro usuario del bufete (idempotente por clave). Se invoca dentro de la transaccion del caso. */
    public boolean avisar(Aviso aviso) {
        return repo.insertar(aviso);
    }

    @Transactional(readOnly = true)
    public Pagina<Notificacion> listar(UsuarioSesion u, boolean soloNoLeidas, int pagina, int tamano) {
        exigirMiembro(u);
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        return new Pagina<>(repo.listar(u.bufeteId(), u.usuarioId(), soloNoLeidas, p, t), p, t,
                repo.contar(u.bufeteId(), u.usuarioId(), soloNoLeidas));
    }

    public void leer(UsuarioSesion u, UUID id) {
        exigirMiembro(u);
        if (!repo.existe(u.bufeteId(), u.usuarioId(), id)) {
            throw ApiException.noEncontrado();
        }
        repo.marcarLeida(u.bufeteId(), u.usuarioId(), id);
    }

    public int leerTodas(UsuarioSesion u) {
        exigirMiembro(u);
        return repo.marcarTodas(u.bufeteId(), u.usuarioId());
    }

    @Transactional(readOnly = true)
    public Contadores contadores(UsuarioSesion u) {
        exigirMiembro(u);
        return repo.contadores(u.bufeteId(), u.usuarioId());
    }

    private static void exigirMiembro(UsuarioSesion u) {
        if (u.bufeteId() == null) {
            throw ApiException.noEncontrado();
        }
    }
}
