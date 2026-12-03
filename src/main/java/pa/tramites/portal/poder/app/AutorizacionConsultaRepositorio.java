package pa.tramites.portal.poder.app;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.poder.dominio.PoderVistas.Autorizacion;
import pa.tramites.portal.poder.dominio.PoderVistas.Aviso;

/** Puerto de autorizaciones de consulta y aviso de privacidad. Exige transaccion con contexto de bufete (RLS). */
public interface AutorizacionConsultaRepositorio {

    /** Datos de una autorizacion nueva ({@code ip}: direccion real de la peticion). */
    record Nueva(UUID id, UUID bufeteId, UUID clienteId, String finalidad, String baseAplicable, UUID avisoId,
                 List<String> entidades, UUID registradaPor, String ip, UUID evidenciaDocumentoId,
                 LocalDate vigenteHasta) { }

    /** Aviso vigente en la fecha de negocio dada (el de {@code vigente_desde} mas reciente). */
    Optional<Aviso> avisoVigente(LocalDate hoy);

    void insertar(Nueva nueva);

    Optional<Autorizacion> buscar(UUID bufeteId, UUID id);

    List<Autorizacion> deCliente(UUID bufeteId, UUID clienteId);

    /** Revoca una vez (0 = ya revocada o inexistente). */
    int revocar(UUID bufeteId, UUID id, UUID por, String motivo);

    /** True si la sesion puede ver el documento (relacion de acceso en SQL, {@code fn_acceso_documento}). */
    boolean documentoAccesible(UUID documentoId);

    /** True si hay una autorizacion vigente del cliente que cubra la entidad (insumo de la F7). */
    boolean hayVigente(UUID bufeteId, UUID clienteId, String entidad, LocalDate hoy);

    /** Identificador de la autorizacion vigente mas reciente que cubre la entidad (la F7 la enlaza a cada consulta). */
    Optional<UUID> idVigente(UUID bufeteId, UUID clienteId, String entidad, LocalDate hoy);
}
