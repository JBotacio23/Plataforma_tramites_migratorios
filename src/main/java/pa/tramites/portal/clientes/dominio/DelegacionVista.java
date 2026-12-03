package pa.tramites.portal.clientes.dominio;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Delegacion de un cliente (o de un caso) a un asistente. {@code estado} se calcula: VIGENTE, VENCIDA o REVOCADA.
 * Incluye nombres de persona y cliente para el dialogo de confirmacion sensible (HU-136).
 */
public record DelegacionVista(
        UUID delegacionId,
        UUID asistenteId,
        String asistenteNombre,
        UUID clienteId,
        String clienteNombre,
        UUID expedienteId,
        String expedienteCodigo,
        boolean permiteEdicion,
        UUID otorgadaPor,
        String otorgadaPorNombre,
        OffsetDateTime desde,
        OffsetDateTime hasta,
        OffsetDateTime revocadaEn,
        UUID revocadaPor,
        String motivoRevocacion,
        String estado) { }
