package pa.tramites.portal.clientes.app;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.clientes.dominio.DelegacionVista;

/** Puerto de persistencia de delegaciones. Exige transaccion con contexto de bufete (RLS). */
public interface DelegacionRepositorio {

    /** Delegacion no revocada para la misma combinacion asistente/cliente/caso; {@code vigente} = no vencida. */
    record Existente(UUID delegacionId, boolean vigente) { }

    Optional<Existente> buscarNoRevocada(UUID bufeteId, UUID asistenteId, UUID clienteId, UUID expedienteId);

    /** Datos de una delegacion nueva. */
    record Nueva(UUID id, UUID bufeteId, UUID asistenteId, UUID clienteId, UUID expedienteId, boolean permiteEdicion,
                 UUID otorgadaPor, OffsetDateTime hasta) { }

    void insertar(Nueva nueva);

    /** Revoca si sigue sin revocar; devuelve filas afectadas. */
    int revocar(UUID bufeteId, UUID delegacionId, UUID actorId, String motivo);

    List<DelegacionVista> listar(UUID bufeteId, UUID clienteId);

    Optional<DelegacionVista> buscar(UUID bufeteId, UUID clienteId, UUID delegacionId);

    /** True si el usuario tiene una delegacion VIGENTE de todo el cliente que incluye edicion. */
    boolean delegadoPuedeEditar(UUID bufeteId, UUID clienteId, UUID usuarioId);

    /** Responsable del expediente si pertenece al cliente (vacio si no existe o es de otro cliente). */
    Optional<UUID> responsableDeExpediente(UUID bufeteId, UUID clienteId, UUID expedienteId);
}
