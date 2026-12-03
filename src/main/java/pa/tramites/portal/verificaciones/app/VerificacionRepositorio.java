package pa.tramites.portal.verificaciones.app;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.verificaciones.dominio.EstadoConsulta;
import pa.tramites.portal.verificaciones.dominio.OrigenConsulta;

/**
 * Puerto de persistencia de las comprobaciones. Exige transaccion con contexto de bufete (RLS). Las lecturas por id
 * filtran por la relacion con el expediente en SQL ({@code fn_nivel_expediente}).
 */
public interface VerificacionRepositorio {

    /** Requisito de verificacion de la version ACTUAL del expediente, con lo necesario para decidir. */
    record RequisitoVer(UUID requisitoId, UUID versionId, int versionNumero, EstadoVersion versionEstado, int datosRevision,
                        UUID expedienteId, UUID clienteId, UUID responsableId, String codigo, String nombre, String entidad,
                        String verificacionTipo, List<String> parametrosCampos, boolean obligatorio, boolean aplica) { }

    /** Comprobacion con los datos de su requisito; {@code intentos} cuenta los intentos reales (sin limite local). */
    record ConsultaFila(UUID id, UUID requisitoId, UUID versionId, UUID expedienteId, String requisitoCodigo,
                        String requisitoNombre, String entidad, String verificacionTipo, byte[] parametrosHash,
                        int datosRevision, EstadoConsulta estado, Boolean coincide, OrigenConsulta origen, String referencia,
                        UUID autorizacionId, boolean vigente, OffsetDateTime consultadaEn, LocalDate validaHasta,
                        String invalidadaMotivo, EstadoConsulta estadoPrevio, String fuenteManual, UUID registradaPor,
                        String registradaNombre, int intentos) { }

    /** Consulta nueva. */
    record Nueva(UUID id, UUID bufeteId, UUID expedienteId, UUID versionId, UUID requisitoId, String entidad,
                 byte[] parametrosHash, int datosRevision, EstadoConsulta estado, Boolean coincide, OrigenConsulta origen,
                 String referencia, UUID autorizacionId, LocalDate validaHasta, String fuenteManual, UUID registradaPor) { }

    /** Intento tecnico contra el conector. */
    record IntentoFila(int numero, UUID correlacion, OffsetDateTime inicio, OffsetDateTime fin, String resultadoTecnico,
                       String codigoError, boolean simulado) { }

    /** Comprobacion que acaba de caducar (para avisar al responsable). */
    record Caducada(UUID consultaId, UUID expedienteId, String expedienteCodigo, UUID responsableId, String requisitoNombre) { }

    Optional<RequisitoVer> requisito(UUID bufeteId, UUID expedienteId, UUID requisitoId);

    List<RequisitoVer> requisitos(UUID bufeteId, UUID expedienteId);

    /** Comprobacion visible para la sesion (relacion con el expediente). */
    Optional<ConsultaFila> consulta(UUID bufeteId, UUID consultaId);

    Optional<ConsultaFila> vigenteDe(UUID bufeteId, UUID requisitoId);

    List<ConsultaFila> vigentesDeVersion(UUID bufeteId, UUID versionId);

    /** Todas las comprobaciones del requisito (la vigente y las anteriores), de la mas reciente a la mas antigua. */
    List<ConsultaFila> historial(UUID bufeteId, UUID requisitoId);

    /** La comprobacion deja de ser la vigente del requisito (queda como historial). */
    int desvigentar(UUID bufeteId, UUID requisitoId);

    void insertar(Nueva nueva);

    /** DESCONOCIDO / SIN_CONEXION / PENDIENTE vuelve a PENDIENTE para un reintento. */
    int fijarPendiente(UUID bufeteId, UUID consultaId);

    /** Aplica la respuesta a una consulta PENDIENTE; 0 si ya no lo estaba (p. ej. fue invalidada). */
    int aplicarRespuesta(UUID bufeteId, UUID consultaId, EstadoConsulta estado, Boolean coincide, OrigenConsulta origen,
                         String referencia, LocalDate validaHasta, int datosRevision);

    /** Invalida conservando el estado previo; 0 si ya estaba invalidada. */
    int invalidar(UUID bufeteId, UUID consultaId, String motivo);

    /** Una consulta que sigue valida acompana la nueva revision de datos. */
    int sincronizarRevision(UUID bufeteId, UUID consultaId, int datosRevision);

    int numeroIntento(UUID bufeteId, UUID consultaId);

    void insertarIntento(UUID bufeteId, UUID consultaId, int numero, UUID correlacion, OffsetDateTime inicio,
                         OffsetDateTime fin, String resultadoTecnico, String codigoError, boolean simulado);

    List<IntentoFila> intentos(UUID bufeteId, UUID consultaId);

    /** Marca CADUCADA las comprobaciones COINCIDE cuya vigencia termino (inclusive hasta el dia indicado). */
    List<Caducada> caducarVencidas(UUID bufeteId);

    /** Copia a una version nueva las comprobaciones COINCIDE vigentes de la version de origen; devuelve cuantas. */
    int copiarVigentes(UUID bufeteId, UUID versionOrigen, UUID versionNueva, UUID por);
}
