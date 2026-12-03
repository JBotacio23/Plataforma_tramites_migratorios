package pa.tramites.portal.verificaciones.dominio;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Persona;
import pa.tramites.portal.integraciones.dominio.ModoIntegracion;

/**
 * Vistas de las comprobaciones. {@code coincide} viaja SIEMPRE (nulo = sin respuesta valida: pendiente, desconocido, sin
 * conexion, caducada o invalidada). Nunca incluyen los valores transmitidos ni copia de datos de la entidad.
 */
public final class VerificacionVistas {

    private VerificacionVistas() { }

    /**
     * Una comprobacion. {@code sello}: {@code SIMULADO} o {@code MANUAL} cuando aplica (null si es de la entidad real);
     * {@code puedeReintentar}: sin conexion / desconocido y aun quedan intentos.
     */
    public record ConsultaVista(UUID id, UUID requisitoId, String requisitoCodigo, String requisitoNombre, String entidad,
                                String verificacionTipo, EstadoConsulta estado, String etiqueta,
                                @JsonInclude(JsonInclude.Include.ALWAYS) Boolean coincide, OrigenConsulta origen,
                                String sello, String referencia, String fuenteManual, OffsetDateTime consultadaEn,
                                LocalDate validaHasta, int datosRevision, boolean vigente, String invalidadaMotivo,
                                EstadoConsulta estadoPrevio, int intentos, int maxIntentos, boolean puedeReintentar,
                                Persona registradaPor) { }

    /** Requisito de verificacion de la version actual con su ultima comprobacion y si puede ejecutarse ahora. */
    public record RequisitoVerificacion(UUID requisitoId, String codigo, String nombre, String entidad,
                                        String verificacionTipo, boolean obligatorio, boolean aplica,
                                        List<String> parametrosCampos, ConsultaVista consulta, String estadoVisible,
                                        ModoIntegracion modoConector, boolean autorizacionVigente, boolean puedeComprobar,
                                        String motivoNoComprobar) { }

    /** VER-02: estado vigente por requisito de la version actual. */
    public record VerificacionesExpediente(UUID expedienteId, UUID versionId, int versionNumero, EstadoVersion versionEstado,
                                           int datosRevision, boolean editable, List<RequisitoVerificacion> requisitos) { }

    /** Un intento tecnico contra el conector (sin datos personales). */
    public record IntentoVista(int numero, UUID correlacion, OffsetDateTime inicio, OffsetDateTime fin, long duracionMs,
                               String resultadoTecnico, String codigoError, boolean simulado) { }

    /** VER-03: historial de intentos de la comprobacion y las anteriores del mismo requisito. */
    public record HistorialConsulta(ConsultaVista consulta, List<IntentoVista> intentos, List<ConsultaVista> anteriores) { }

    /** Campo del contrato minimo con el valor que se transmitiria. */
    public record CampoContrato(String clave, String etiqueta, String valor, boolean presente) { }

    /** VER-07: vista previa de lo que se enviaria a la entidad (y nada mas). */
    public record ContratoVista(UUID requisitoId, String codigo, String nombre, String entidad, String verificacionTipo,
                                ModoIntegracion modoConector, List<CampoContrato> campos, List<String> faltantes,
                                boolean autorizacionVigente, boolean listo, String leyenda) { }
}
