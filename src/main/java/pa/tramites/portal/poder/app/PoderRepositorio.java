package pa.tramites.portal.poder.app;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.poder.dominio.EstadoRepresentacion;
import pa.tramites.portal.poder.dominio.PoderVistas.Decision;

/**
 * Puerto de persistencia de poderes. Exige transaccion con contexto de bufete (RLS). {@link #visible} aplica en SQL la
 * relacion de acceso (cliente, representado/registrador o revisor independiente); {@link #buscar} solo RLS (uso
 * interno tras decidir el acceso por otra via, p. ej. el administrador que revoca).
 */
public interface PoderRepositorio {

    /** Datos de un poder nuevo (nace EN_REVISION). */
    record Nuevo(UUID id, UUID bufeteId, UUID clienteId, UUID abogadoId, String alcance, List<String> facultades,
                 LocalDate desde, LocalDate hasta, String referenciaDocumental, UUID registradaPor) { }

    /** Fila del poder con los nombres ya resueltos. */
    record Fila(UUID id, UUID clienteId, String clienteNombre, UUID abogadoId, String abogadoNombre, String alcance,
                List<String> facultades, LocalDate desde, LocalDate hasta, EstadoRepresentacion estado, UUID documentoId,
                String referenciaDocumental, UUID registradaPorId, String registradaPorNombre,
                OffsetDateTime registradaEn, OffsetDateTime revocadaEn, String motivoRevocacion, int revision) { }

    /** Estado de seguridad y huella (hex) del documento de soporte. */
    record Soporte(String estadoSeguridad, String sha256Hex) { }

    /** Datos del responsable de un expediente para decidir si puede actuar. */
    record BaseActuar(UUID clienteId, UUID responsableId, boolean responsableActivo, boolean responsableAbogado,
                      LocalDate idoneidadVigenteHasta) { }

    void insertar(Nuevo nuevo);

    Optional<Fila> buscar(UUID bufeteId, UUID id);

    /** Poder visible para la sesion (relacion con el cliente, representado/registrador, o revisor independiente). */
    Optional<Fila> visible(UUID bufeteId, UUID id);

    List<Fila> deCliente(UUID bufeteId, UUID clienteId);

    /** Poderes EN_REVISION en los que la sesion NO es el abogado representado ni quien los registro. */
    List<Fila> pendientes(UUID bufeteId);

    /** Poderes de un abogado sobre un cliente (para explicar por que no puede actuar). */
    List<Fila> deAbogadoYCliente(UUID bufeteId, UUID clienteId, UUID abogadoId);

    List<Decision> decisiones(UUID bufeteId, UUID id);

    void insertarDecision(UUID bufeteId, UUID id, UUID revisorId, String decision, String motivo, String evidenciaJson);

    /** EN_REVISION -> APROBADA | RECHAZADA con control de revision (0 = conflicto). */
    int cambiarEstado(UUID bufeteId, UUID id, EstadoRepresentacion nuevo, int revision);

    /** APROBADA -> REVOCADA con control de revision (0 = conflicto). */
    int revocar(UUID bufeteId, UUID id, UUID por, String motivo, int revision);

    /** Fija el documento de soporte mientras el poder esta en revision (0 = conflicto). */
    int fijarDocumento(UUID bufeteId, UUID id, UUID documentoId, int revision);

    Optional<Soporte> soporte(UUID bufeteId, UUID documentoId);

    Optional<BaseActuar> baseActuar(UUID bufeteId, UUID expedienteId);

    /** Resultado de la funcion SQL {@code fn_puede_actuar} (la misma que usan los triggers de la F8). */
    boolean puedeActuarSql(UUID expedienteId, LocalDate fecha, String facultad);
}
