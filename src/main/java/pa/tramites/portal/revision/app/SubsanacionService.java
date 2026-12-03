package pa.tramites.portal.revision.app;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.IdempotenciaService;
import pa.tramites.portal.comun.IdempotenciaService.Resultado;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.formularios.app.FormularioRepositorio;
import pa.tramites.portal.revision.app.RevisionRepositorio.BaseRevision;
import pa.tramites.portal.revision.dominio.RevisionVistas.Subsanacion;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;
import pa.tramites.portal.verificaciones.app.VerificacionService;

/**
 * Subsanacion (REV-08; HU-098; D07): abre una NUEVA version en BORRADOR enlazada a su origen, que se conserva. Dos casos:
 * (a) el revisor observo la version remitida (queda SUPERADA y el caso vuelve a BORRADOR) o (b) el SNM notifico que hay
 * que subsanar tras la presentacion (la version presentada sigue APROBADA y el seguimiento externo no cambia). La nueva
 * version copia los datos, lo ya aceptado y las comprobaciones aun vigentes; lo observado se vuelve a cargar.
 */
@Service
@Transactional
public class SubsanacionService {

    private static final String OBJ_EXPEDIENTE = "EXPEDIENTE";

    private final RevisionRepositorio repo;
    private final AutorizacionRecurso autorizacion;
    private final FormularioRepositorio formularioRepo;
    private final VerificacionService verificaciones;
    private final IdempotenciaService idempotencia;
    private final AuditoriaService auditoria;

    public SubsanacionService(RevisionRepositorio repo, AutorizacionRecurso autorizacion, FormularioRepositorio formularioRepo,
                              VerificacionService verificaciones, IdempotenciaService idempotencia, AuditoriaService auditoria) {
        this.repo = repo;
        this.autorizacion = autorizacion;
        this.formularioRepo = formularioRepo;
        this.verificaciones = verificaciones;
        this.idempotencia = idempotencia;
        this.auditoria = auditoria;
    }

    public Resultado<Subsanacion> crear(UsuarioSesion u, UUID expedienteId, int revision, String clave) {
        String ruta = "POST /expedientes/" + expedienteId + "/subsanacion";
        return idempotencia.ejecutar(u.usuarioId(), clave, ruta, Map.of("revision", revision), Subsanacion.class,
                () -> crearInterno(u, expedienteId, revision));
    }

    private Subsanacion crearInterno(UsuarioSesion u, UUID expedienteId, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelExpediente(expedienteId);
        autorizacion.exigir(Permiso.REMITIR_REVISION);
        BaseRevision b = repo.base(bufete, expedienteId, true).orElseThrow(ApiException::noEncontrado);
        if (!u.usuarioId().equals(b.responsableId()) || !u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo el abogado responsable abre una subsanación.");
        }
        if (b.cerrado()) {
            throw ApiException.conflicto("EXPEDIENTE_CERRADO", "El expediente está cerrado.");
        }
        boolean observada = b.versionEstado() == EstadoVersion.OBSERVADA;
        boolean tras = b.versionEstado() == EstadoVersion.APROBADA
                && (b.seguimiento() == Seguimiento.PRESENTADO || b.seguimiento() == Seguimiento.EN_TRAMITE)
                && repo.subsanacionSolicitada(bufete, expedienteId);
        if (!observada && !tras) {
            throw ApiException.conflicto("SUBSANACION_NO_APLICA",
                    "Solo se abre una subsanación sobre una versión observada por el revisor o tras una notificación del SNM "
                            + "que la exija.");
        }
        if (b.revision() != revision) {
            throw ApiException.conflictoRevision(b.revision());
        }
        UUID nueva = UUID.randomUUID();
        if (observada) {
            // El origen conserva su historial: OBSERVADA -> SUPERADA al abrir la nueva version (plan 4.5).
            repo.superarVersion(bufete, b.versionId());
        }
        int numero = repo.crearVersionSubsanacion(bufete, b.versionId(), nueva);
        int adjuntos = repo.copiarAdjuntos(bufete, b.versionId(), nueva, u.usuarioId());
        int comprobaciones = verificaciones.copiarAVersionNueva(bufete, b.versionId(), nueva, u.usuarioId());
        repo.apuntarVersionActual(bufete, expedienteId, nueva);
        formularioRepo.registrarPreparador(bufete, nueva, u.usuarioId());
        Fase fase = b.seguimiento() == Seguimiento.NO_PRESENTADO ? Fase.BORRADOR : b.fase();
        if (repo.fijarFase(bufete, expedienteId, fase, revision) == 0) {
            throw ApiException.conflictoRevision(repo.base(bufete, expedienteId, false).orElseThrow(ApiException::noEncontrado).revision());
        }
        auditoria.registrarDe(u, Acciones.SUBSANACION_CREADA, OBJ_EXPEDIENTE, expedienteId,
                Map.of("origen", b.versionNumero(), "nueva", numero, "adjuntosCopiados", adjuntos,
                        "comprobacionesCopiadas", comprobaciones, "trasPresentacion", tras));
        BaseRevision despues = repo.base(bufete, expedienteId, false).orElseThrow(ApiException::noEncontrado);
        return new Subsanacion(expedienteId, b.codigo(), nueva, numero, despues.versionEstado(), b.versionId(),
                b.versionNumero(), observada ? EstadoVersion.SUPERADA : b.versionEstado(), despues.fase(), despues.revision(),
                adjuntos, comprobaciones);
    }
}
