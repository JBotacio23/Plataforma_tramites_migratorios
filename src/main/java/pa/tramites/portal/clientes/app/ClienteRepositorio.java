package pa.tramites.portal.clientes.app;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.clientes.dominio.AsignacionVista;
import pa.tramites.portal.clientes.dominio.ClienteAdmin;
import pa.tramites.portal.clientes.dominio.ClienteEstado;
import pa.tramites.portal.clientes.dominio.ClienteResumen;
import pa.tramites.portal.clientes.dominio.FichaCliente;

/**
 * Puerto de persistencia de la cartera. Todas las operaciones exigen transaccion con contexto de bufete (RLS) y la
 * cartera se filtra EN SQL por la relacion del usuario de la sesion ({@code portal.fn_nivel_cliente}).
 */
public interface ClienteRepositorio {

    /** Datos de un cliente nuevo (pasaporte y RUEX tal como se guardaran; la BD calcula el pasaporte normalizado). */
    record Nuevo(UUID id, UUID bufeteId, String nombres, String apellidos, LocalDate fechaNacimiento, short nacionalidadId,
                 String pasaporte, String ruex, String telefono, String emailContacto, String direccionPa,
                 UUID titularId, UUID creadoPor) { }

    /** Datos de identidad y contacto corregibles (CLI-04); el RUEX y el titular tienen sus propias operaciones. */
    record Datos(String nombres, String apellidos, LocalDate fechaNacimiento, short nacionalidadId, String pasaporte,
                 String telefono, String emailContacto, String direccionPa) { }

    /**
     * Filtros de cartera. {@code tokens}: palabras del nombre (ya escapadas para LIKE); {@code ruex} normalizado;
     * {@code estado} nulo = todos.
     */
    record Filtro(List<String> tokens, String ruex, ClienteEstado estado, UUID titularId) { }

    /** Ficha SIN nivel ni acciones (el servicio las completa tras decidir el acceso). */
    Optional<FichaCliente> buscar(UUID bufeteId, UUID id);

    boolean existeNacionalidad(short nacionalidadId);

    Optional<UUID> buscarPorIdentidad(UUID bufeteId, short nacionalidadId, String pasaporteNormalizado);

    Optional<UUID> buscarPorRuex(UUID bufeteId, String ruex);

    void insertar(Nuevo nuevo);

    /** Devuelve filas afectadas (0 = revision obsoleta o inexistente). */
    int actualizarDatos(UUID bufeteId, UUID id, Datos datos, int revision);

    int actualizarRuex(UUID bufeteId, UUID id, String ruex, int revision);

    /** Cambia el titular (la BD exige motivo via {@link #fijarMotivo}); revision nula = sin control. */
    int cambiarTitular(UUID bufeteId, UUID id, UUID titularId, Integer revision);

    int cambiarEstado(UUID bufeteId, UUID id, ClienteEstado estado, Integer revision);

    /** Fija el motivo de la asignacion para los triggers de historial (alcance de la transaccion). */
    void fijarMotivo(String motivo);

    /** Bitacora de correccion de datos: solo NOMBRES de campos (minimizacion). */
    void registrarCambio(UUID bufeteId, UUID clienteId, UUID actorId, List<String> campos);

    List<ClienteResumen> cartera(UUID bufeteId, Filtro filtro, int pagina, int tamano);

    /** Total DESPUES de aplicar permisos y filtros (HU-032). */
    long contarCartera(UUID bufeteId, Filtro filtro);

    List<ClienteAdmin> carteraAdmin(UUID bufeteId, Filtro filtro, int pagina, int tamano);

    long contarCarteraAdmin(UUID bufeteId, Filtro filtro);

    Optional<ClienteAdmin> buscarAdmin(UUID bufeteId, UUID id);

    /** Clientes de los que el integrante es titular (para reasignar al desactivarlo, EQP-14). */
    List<ClienteAdmin> clientesDeTitular(UUID bufeteId, UUID miembroId);

    List<AsignacionVista> historialTitular(UUID bufeteId, UUID clienteId);

    /** Expedientes del cliente que no estan cerrados. */
    long contarExpedientesAbiertos(UUID bufeteId, UUID clienteId);
}
