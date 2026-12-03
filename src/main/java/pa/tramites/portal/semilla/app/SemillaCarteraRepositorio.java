package pa.tramites.portal.semilla.app;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/** Persistencia de la semilla de cartera y expedientes de demostracion. Exige contexto de bufete (RLS). */
public interface SemillaCarteraRepositorio {

    /** Escenario de la version del expediente sembrado. */
    enum EscenarioVersion { BORRADOR, REMITIDA, SUBSANACION, APROBADA }

    /** Cliente de demostracion (pasaporte con prefijo DEMO-). */
    record Cliente(String nombres, String apellidos, short nacionalidadId, String pasaporte, String ruex,
                   LocalDate fechaNacimiento) { }

    /** Expediente de demostracion en un estado concreto. */
    record Expediente(String modalidad, String fase,
                      String seguimiento, EscenarioVersion version, LocalDate venceEn, String venceMotivo,
                      boolean cerrado) { }

    Optional<UUID> miembro(UUID bufeteId, String email);

    Optional<UUID> cliente(UUID bufeteId, short nacionalidadId, String pasaporte);

    /** Cliente del bufete por su pasaporte sembrado (prefijo DEMO-). */
    Optional<UUID> clientePorPasaporte(UUID bufeteId, String pasaporte);

    UUID insertarCliente(UUID bufeteId, Cliente cliente, UUID titularId);

    void archivarCliente(UUID bufeteId, UUID clienteId);

    /** Inserta una delegacion; {@code revocada} la revoca de inmediato (para mostrar el historial). */
    void delegar(UUID bufeteId, UUID asistenteId, UUID clienteId, UUID expedienteId, UUID otorgante,
                 boolean permiteEdicion, boolean revocada);

    Optional<UUID> expediente(UUID bufeteId, UUID clienteId, String modalidad);

    /** Deja vencida (como si hubieran pasado los dias de vigencia) la comprobacion COINCIDE vigente mas antigua del caso. */
    int vencerUnaComprobacion(UUID bufeteId, UUID expedienteId);

    /** Crea el expediente completo (versiones, hitos, requisitos) en el estado pedido; devuelve su id. */
    UUID insertarExpediente(UUID bufeteId, UUID clienteId, UUID responsableId, UUID revisorId, Expediente datos);
}
