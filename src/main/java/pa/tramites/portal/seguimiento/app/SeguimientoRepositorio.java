package pa.tramites.portal.seguimiento.app;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.seguimiento.dominio.SeguimientoVistas.ActuacionVista;
import pa.tramites.portal.seguimiento.dominio.TipoActuacion;

/** Puerto de persistencia del seguimiento SNM. Exige transaccion con contexto de bufete (RLS). */
public interface SeguimientoRepositorio {

    /** Expediente con la version aprobada (la presentada) y la ultima fecha de actuacion. */
    record BaseSeguimiento(UUID expedienteId, String codigo, UUID clienteId, UUID responsableId, Fase fase,
                           Seguimiento seguimiento, boolean cerrado, int revision, UUID versionAprobadaId,
                           UUID versionActualId, EstadoVersion versionActualEstado, OffsetDateTime ultimaFecha,
                           OffsetDateTime aprobadaEn) { }

    /** Actuacion nueva. */
    record Nueva(UUID id, UUID bufeteId, UUID expedienteId, UUID versionId, TipoActuacion tipo, OffsetDateTime fechaEfectiva,
                 OffsetDateTime fechaCita, String referencia, String detalle, UUID representacionId,
                 boolean requiereSubsanacion, UUID registradaPor) { }

    /** Toma el candado de la fila del expediente si {@code bloquear}. */
    Optional<BaseSeguimiento> base(UUID bufeteId, UUID expedienteId, boolean bloquear);

    void insertar(Nueva nueva);

    Optional<ActuacionVista> buscar(UUID bufeteId, UUID actuacionId);

    /** Linea de tiempo ordenada por fecha efectiva (y registro). */
    List<ActuacionVista> actuaciones(UUID bufeteId, UUID expedienteId);

    boolean subsanacionSolicitada(UUID bufeteId, UUID expedienteId);
}
