package pa.tramites.portal.expedientes.dominio;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import pa.tramites.portal.seguridad.NivelAcceso;

/**
 * Vistas de expedientes. {@code fase} (preparacion interna) y {@code seguimiento} (SNM) son atributos separados y se
 * muestran siempre por separado (plan 4.5). {@code vencido} = fecha limite anterior a hoy y expediente no cerrado.
 */
public final class ExpedienteVistas {

    private ExpedienteVistas() { }

    /** Persona del bufete (solo id y nombre). */
    public record Persona(UUID id, String nombre) { }

    /** Fila de listado (EXP-02, CLI-15). */
    public record Resumen(UUID id, String codigo, UUID clienteId, String clienteNombre, short modalidadId,
                          String modalidadCodigo, String modalidadNombre, boolean esResidencia, Fase fase,
                          Seguimiento seguimiento, Persona responsable, Persona revisor, LocalDate venceEn,
                          String venceMotivo, boolean vencido, OffsetDateTime creadoEn, int revision,
                          NivelAcceso nivel, OffsetDateTime remitidaEn) { }

    /** Version del formulario fijada al abrir el expediente (HU-056). */
    public record FormularioFijado(UUID id, int numero, String estado, String fuente, LocalDate fechaRevision,
                                   boolean aValidar) { }

    /** Version actual del expediente. */
    public record VersionActual(UUID id, int numero, EstadoVersion estado, int datosRevision) { }

    /** Requisito aplicable al expediente y su estado de evidencia. */
    public record Requisito(UUID id, String codigo, String nombre, String tipo, boolean obligatorio, boolean aplica,
                            EstadoRequisito estado, String observacion) { }

    /** Acciones que la sesion puede intentar sobre el expediente (el servidor siempre decide). */
    public record Permitidas(boolean asignarRevisor, boolean registrarVencimiento, boolean delegar) { }

    /** Detalle (EXP-03). */
    public record Detalle(UUID id, String codigo, UUID clienteId, String clienteNombre, short modalidadId,
                          String modalidadCodigo, String modalidadNombre, boolean esResidencia, Fase fase,
                          Seguimiento seguimiento, Persona responsable, Persona revisor, LocalDate venceEn,
                          String venceMotivo, boolean vencido, boolean esDemostracion, OffsetDateTime cerradoEn,
                          OffsetDateTime creadoEn, int revision, NivelAcceso nivel, FormularioFijado formulario,
                          VersionActual versionActual, List<Requisito> requisitos, Permitidas acciones) { }

    /** Datos minimos para decidir (sin relacion de acceso): usado por reasignaciones y reglas. */
    public record Base(UUID id, String codigo, UUID clienteId, UUID titularId, UUID responsableId, UUID revisorId,
                       Fase fase, Seguimiento seguimiento, boolean cerrado, LocalDate venceEn, int revision) { }

    /** Vista minimizada para el administrador (sin datos del cliente mas alla del nombre). */
    public record Admin(UUID id, String codigo, UUID clienteId, String clienteNombre, String modalidadCodigo,
                        Fase fase, Seguimiento seguimiento, Persona responsable, LocalDate venceEn, boolean vencido,
                        int revision) { }

    /** Elemento de la agenda (EXP-11, EXP-08): vencimiento o cita ({@code fechaHora} solo en las citas). */
    public record AgendaItem(String tipo, LocalDate fecha, UUID expedienteId, String codigo, String clienteNombre,
                             Persona responsable, String detalle, boolean vencido, OffsetDateTime fechaHora) { }
}
