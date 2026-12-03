package pa.tramites.portal.clientes.app;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.clientes.dominio.ClienteEstado;
import pa.tramites.portal.clientes.dominio.DelegacionVista;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.equipo.dominio.Miembro;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.NivelAcceso;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Delegaciones a asistentes (HU-015, HU-016; caso de seguridad 4). La relacion se evalua en SQL en CADA peticion, de
 * modo que revocar una delegacion deniega la siguiente peticion del asistente (404). Delegar no concede poder (D03).
 */
@Service
@Transactional
public class DelegacionService {

    private static final String OBJ_DELEGACION = "DELEGACION";
    private static final String ASISTENTE_ID = "asistenteId";

    /** Nueva delegacion: {@code expedienteId} nulo delega todo el cliente. */
    public record Delegar(UUID asistenteId, UUID expedienteId, boolean permiteEdicion, OffsetDateTime hasta) { }

    private final DelegacionRepositorio delegaciones;
    private final ClienteRepositorio clientes;
    private final MiembroRepositorio miembros;
    private final AutorizacionRecurso autorizacion;
    private final AuditoriaService auditoria;

    public DelegacionService(DelegacionRepositorio delegaciones, ClienteRepositorio clientes,
                             MiembroRepositorio miembros, AutorizacionRecurso autorizacion, AuditoriaService auditoria) {
        this.delegaciones = delegaciones;
        this.clientes = clientes;
        this.miembros = miembros;
        this.autorizacion = autorizacion;
        this.auditoria = auditoria;
    }

    /** CLI-11: el titular delega el cliente; titular o responsable delegan un caso concreto. */
    public DelegacionVista otorgar(UsuarioSesion u, UUID clienteId, Delegar cmd) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelCliente(clienteId);
        if (!u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo un abogado delega clientes o casos.");
        }
        var cliente = clientes.buscar(bufete, clienteId).orElseThrow(ApiException::noEncontrado);
        if (cliente.estado() == ClienteEstado.ARCHIVADO) {
            throw ApiException.conflicto("CLIENTE_ARCHIVADO", "El cliente está archivado; reactívelo para delegarlo.");
        }
        exigirFacultad(u, bufete, clienteId, nivel, cmd.expedienteId());
        if (cmd.hasta() != null && !cmd.hasta().isAfter(OffsetDateTime.now())) {
            throw ApiException.invalido("VALIDACION", "La fecha de fin debe ser futura.",
                    List.of(new ApiException.Campo("hasta", "Debe ser posterior a este momento")));
        }
        exigirAsistente(bufete, cmd.asistenteId());
        liberarPrevia(u, bufete, clienteId, cmd);
        UUID id = UUID.randomUUID();
        delegaciones.insertar(new DelegacionRepositorio.Nueva(id, bufete, cmd.asistenteId(), clienteId, cmd.expedienteId(),
                cmd.permiteEdicion(), u.usuarioId(), cmd.hasta()));
        auditoria.registrarDe(u, Acciones.DELEGACION_OTORGADA, OBJ_DELEGACION, id,
                Map.of("clienteId", clienteId.toString(), ASISTENTE_ID, cmd.asistenteId().toString(),
                        "alcance", cmd.expedienteId() == null ? "CLIENTE" : "EXPEDIENTE",
                        "permiteEdicion", cmd.permiteEdicion()));
        return delegaciones.buscar(bufete, clienteId, id).orElseThrow(ApiException::noEncontrado);
    }

    /** Todo el cliente: solo el titular. Un caso: el titular o el responsable de ese caso. */
    private void exigirFacultad(UsuarioSesion u, UUID bufete, UUID clienteId, NivelAcceso nivel, UUID expedienteId) {
        if (expedienteId == null) {
            if (nivel != NivelAcceso.TITULAR) {
                throw ApiException.prohibido("Solo el abogado titular delega todo el cliente.");
            }
            return;
        }
        UUID responsable = delegaciones.responsableDeExpediente(bufete, clienteId, expedienteId)
                .orElseThrow(ApiException::noEncontrado);
        if (nivel != NivelAcceso.TITULAR && !responsable.equals(u.usuarioId())) {
            throw ApiException.prohibido("Solo el titular o el responsable del caso pueden delegarlo.");
        }
    }

    private void exigirAsistente(UUID bufete, UUID asistenteId) {
        Miembro asistente = miembros.buscar(bufete, asistenteId).orElse(null);
        if (asistente == null || !asistente.activo() || !asistente.roles().contains(Rol.ASISTENTE)) {
            throw ApiException.invalido("ASISTENTE_INVALIDO", "Solo se delega a un asistente activo del bufete.",
                    List.of(new ApiException.Campo(ASISTENTE_ID, "Asistente activo del bufete requerido")));
        }
    }

    /** Una delegacion vigente igual es conflicto; una vencida sin revocar se revoca para poder reemplazarla. */
    private void liberarPrevia(UsuarioSesion u, UUID bufete, UUID clienteId, Delegar cmd) {
        var previa = delegaciones.buscarNoRevocada(bufete, cmd.asistenteId(), clienteId, cmd.expedienteId());
        if (previa.isEmpty()) {
            return;
        }
        if (previa.get().vigente()) {
            throw ApiException.conflicto("DELEGACION_EXISTENTE",
                    "El asistente ya tiene una delegación vigente para este cliente o caso.");
        }
        delegaciones.revocar(bufete, previa.get().delegacionId(), u.usuarioId(), "Vencida; reemplazada por una nueva");
    }

    /** CLI-12: solo el titular ve las delegaciones vigentes y revocadas. */
    @Transactional(readOnly = true)
    public List<DelegacionVista> listar(UsuarioSesion u, UUID clienteId) {
        NivelAcceso nivel = autorizacion.nivelCliente(clienteId);
        if (nivel != NivelAcceso.TITULAR) {
            throw ApiException.prohibido("Solo el abogado titular consulta las delegaciones del cliente.");
        }
        return delegaciones.listar(autorizacion.bufeteDeSesion(), clienteId);
    }

    /** CLI-13: revoca; la siguiente peticion del asistente ya no encuentra el recurso (404). */
    public DelegacionVista revocar(UsuarioSesion u, UUID clienteId, UUID delegacionId, String motivo) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelCliente(clienteId);
        DelegacionVista d = delegaciones.buscar(bufete, clienteId, delegacionId).orElseThrow(ApiException::noEncontrado);
        boolean otorgante = d.otorgadaPor().equals(u.usuarioId());
        if (!u.tieneRol(Rol.ABOGADO) || (nivel != NivelAcceso.TITULAR && !otorgante)) {
            throw ApiException.prohibido("Solo el titular o quien otorgó la delegación puede revocarla.");
        }
        if (d.revocadaEn() != null) {
            throw ApiException.conflicto("DELEGACION_YA_REVOCADA", "La delegación ya estaba revocada.");
        }
        String razon = motivo == null || motivo.isBlank() ? "Revocada por el abogado" : motivo.trim();
        if (delegaciones.revocar(bufete, delegacionId, u.usuarioId(), razon) == 0) {
            throw ApiException.conflicto("DELEGACION_YA_REVOCADA", "La delegación ya estaba revocada.");
        }
        auditoria.registrarDe(u, Acciones.DELEGACION_REVOCADA, OBJ_DELEGACION, delegacionId,
                Map.of("clienteId", clienteId.toString(), ASISTENTE_ID, d.asistenteId().toString(), "motivo", razon));
        return delegaciones.buscar(bufete, clienteId, delegacionId).orElseThrow(ApiException::noEncontrado);
    }
}
