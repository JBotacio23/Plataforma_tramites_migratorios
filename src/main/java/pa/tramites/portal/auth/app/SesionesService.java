package pa.tramites.portal.auth.app;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.CriptoUtil;

/**
 * HU-120/121: sesiones activas de una cuenta (Spring Session JDBC). El id real de sesion es un secreto: la API solo
 * expone un identificador opaco derivado por hash, suficiente para listar y cerrar SUS PROPIAS sesiones.
 */
@Service
public class SesionesService {

    /** Sesion activa de la cuenta, apta para mostrar en la UI. */
    public record SesionActiva(String id, OffsetDateTime creadaEn, OffsetDateTime ultimoAcceso,
                               OffsetDateTime expiraEn, boolean actual) { }

    private final FindByIndexNameSessionRepository<? extends Session> repo;

    public SesionesService(FindByIndexNameSessionRepository<? extends Session> repo) {
        this.repo = repo;
    }

    /** Identificador opaco (no reversible) de una sesion. */
    static String idOpaco(String sessionId) {
        return CriptoUtil.hex(CriptoUtil.sha256(sessionId)).substring(0, 32);
    }

    public List<SesionActiva> listar(UUID usuarioId, String idActual) {
        Map<String, ? extends Session> sesiones = repo.findByPrincipalName(usuarioId.toString());
        return sesiones.values().stream()
                .filter(s -> !s.isExpired())
                .map(s -> new SesionActiva(idOpaco(s.getId()), aFecha(s.getCreationTime().toEpochMilli()),
                        aFecha(s.getLastAccessedTime().toEpochMilli()),
                        aFecha(s.getLastAccessedTime().plus(s.getMaxInactiveInterval()).toEpochMilli()),
                        s.getId().equals(idActual)))
                .sorted(Comparator.comparing(SesionActiva::creadaEn).reversed())
                .toList();
    }

    /** Cierra una sesion PROPIA por su id opaco; 404 uniforme si no existe o es de otra cuenta. */
    public boolean cerrar(UUID usuarioId, String idOpaco, String idActual) {
        for (Session s : repo.findByPrincipalName(usuarioId.toString()).values()) {
            if (idOpaco(s.getId()).equals(idOpaco)) {
                repo.deleteById(s.getId());
                return s.getId().equals(idActual);
            }
        }
        throw ApiException.noEncontrado();
    }

    /** Invalida todas las sesiones de la cuenta salvo {@code excepto} (nulo = todas). Devuelve cuantas cerro. */
    public int invalidarDe(UUID usuarioId, String excepto) {
        int cerradas = 0;
        for (Session s : repo.findByPrincipalName(usuarioId.toString()).values()) {
            if (!s.getId().equals(excepto)) {
                repo.deleteById(s.getId());
                cerradas++;
            }
        }
        return cerradas;
    }

    private static OffsetDateTime aFecha(long milisegundos) {
        return OffsetDateTime.ofInstant(java.time.Instant.ofEpochMilli(milisegundos), ZoneOffset.UTC);
    }
}
