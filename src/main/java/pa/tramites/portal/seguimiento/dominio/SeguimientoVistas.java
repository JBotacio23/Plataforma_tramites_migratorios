package pa.tramites.portal.seguimiento.dominio;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Persona;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.poder.dominio.PoderVistas.PuedeActuar;

/** Vistas del seguimiento ante el SNM. Una actuacion es un registro del abogado (autor y fecha), no una asignacion. */
public final class SeguimientoVistas {

    private SeguimientoVistas() { }

    /** Aviso permanente de que el sistema no se comunica con el SNM. */
    public static final String NOTA_MANUAL = "Registro manual: la plataforma no envía nada al SNM; anota lo que usted hizo o recibió.";

    /** Una actuacion de la linea de tiempo. */
    public record ActuacionVista(UUID id, TipoActuacion tipo, String etiqueta, OffsetDateTime fechaEfectiva,
                                 OffsetDateTime fechaCita, String referencia, String detalle, boolean requiereSubsanacion,
                                 Seguimiento seguimientoResultante, UUID versionId, int versionNumero,
                                 UUID representacionId, Persona registradaPor, OffsetDateTime registradaEn) { }

    /**
     * SNM-02: linea de actuaciones del caso. {@code siguientes}: tipos admitidos por el seguimiento actual;
     * {@code puedeActuar}: solo para el responsable (motivos si no hay poder vigente); {@code puedeRegistrar} resume si
     * la sesion puede registrar ahora. {@code subsanacionSolicitada}: el SNM exigio subsanar y falta abrir la version.
     */
    public record LineaActuaciones(UUID expedienteId, String codigo, Fase fase, Seguimiento seguimiento, int revision,
                                   boolean cerrado, String nota, List<TipoActuacion> siguientes, boolean puedeRegistrar,
                                   PuedeActuar puedeActuar, boolean subsanacionSolicitada, List<ActuacionVista> items) { }

    /** Resultado de registrar una actuacion: la actuacion y el estado del caso despues de ella. */
    public record ResultadoActuacion(ActuacionVista actuacion, Seguimiento seguimiento, Fase fase, boolean cerrado,
                                     int revision) { }
}
