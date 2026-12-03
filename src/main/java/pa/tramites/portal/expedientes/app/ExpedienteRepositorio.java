package pa.tramites.portal.expedientes.app;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.clientes.dominio.AsignacionVista;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.AgendaItem;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Admin;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Base;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Detalle;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Resumen;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;

/**
 * Puerto de persistencia de expedientes. Los listados filtran EN SQL por la relacion del usuario
 * ({@code portal.fn_nivel_expediente}) y el total se cuenta con el mismo predicado (HU-032).
 */
public interface ExpedienteRepositorio {

    /** Orden permitido en listados (lista blanca; nunca texto del cliente). */
    enum Orden { CREADO, VENCE, CODIGO, REMISION }

    /**
     * Filtros combinables, siempre dentro de la cartera autorizada. {@code venceHasta} es INCLUSIVO y excluye cerrados;
     * {@code soloVencidos}: fecha limite anterior a hoy y no cerrado.
     */
    record Filtro(Fase fase, Seguimiento seguimiento, UUID clienteId, LocalDate venceHasta, boolean soloMios,
                  boolean soloVencidos, List<String> tokens, boolean soloRemitidos) { }

    /** Datos de un expediente nuevo. */
    record Nuevo(UUID id, UUID versionId, UUID bufeteId, UUID clienteId, String codigo, short modalidadId,
                 UUID formularioVersionId, UUID responsableId, UUID creadoPor) { }

    String siguienteCodigo();

    void insertar(Nuevo nuevo);

    /** Crea el requisito_expediente de cada requisito de la version del formulario. */
    int crearRequisitos(UUID bufeteId, UUID versionId, UUID formularioVersionId);

    Optional<Detalle> detalle(UUID bufeteId, UUID id);

    Optional<Base> base(UUID bufeteId, UUID id);

    List<Resumen> listar(UUID bufeteId, Filtro filtro, Orden orden, int pagina, int tamano);

    long contar(UUID bufeteId, Filtro filtro);

    /** Vencimientos (y citas desde F8) dentro de la cartera autorizada; extremos de fecha INCLUSIVOS y opcionales. */
    List<AgendaItem> agenda(UUID bufeteId, LocalDate desde, LocalDate hasta, int pagina, int tamano);

    long contarAgenda(UUID bufeteId, LocalDate desde, LocalDate hasta);

    /** Citas futuras (fecha de la cita hoy o posterior) de los casos autorizados, de la mas proxima a la mas lejana. */
    List<AgendaItem> citas(UUID bufeteId, int pagina, int tamano);

    long contarCitas(UUID bufeteId);

    List<AsignacionVista> historialAsignaciones(UUID bufeteId, UUID expedienteId);

    // ===== escrituras con control de revision (0 = revision obsoleta) =====

    void fijarMotivo(String motivo);

    int cambiarResponsable(UUID bufeteId, UUID id, UUID responsableId, int revision);

    int asignarRevisor(UUID bufeteId, UUID id, UUID revisorId, int revision);

    /** Fija o limpia (ambos nulos) el vencimiento. */
    int fijarVencimiento(UUID bufeteId, UUID id, LocalDate venceEn, String motivo, int revision);

    /** True si el usuario edito/preparo alguna version del expediente (independencia del revisor). */
    boolean esPreparador(UUID bufeteId, UUID expedienteId, UUID usuarioId);

    /** Datos del bufete: si es de demostracion (marca el expediente). */
    boolean bufeteEsDemostracion(UUID bufeteId);

    // ===== vistas minimizadas del administrador =====

    List<Admin> listarAdmin(UUID bufeteId, UUID responsableId, UUID clienteId, int pagina, int tamano);

    long contarAdmin(UUID bufeteId, UUID responsableId, UUID clienteId);

    Optional<Admin> buscarAdmin(UUID bufeteId, UUID id);

    List<Admin> expedientesDeResponsable(UUID bufeteId, UUID miembroId);
}
