package pa.tramites.portal.formularios.dominio;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import pa.tramites.portal.catalogo.dominio.ReglaFecha;
import pa.tramites.portal.catalogo.dominio.TipoCampo;
import pa.tramites.portal.expedientes.dominio.EstadoRequisito;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;

/**
 * Vistas del formulario dinamico (FRM-01..05). El esquema viene del catalogo y queda FIJO por expediente (HU-056);
 * {@code visible} y {@code requeridoEfectivo} los calcula el servidor para los valores guardados, pero el frontend
 * puede reevaluar las condiciones ({@code visibleSi}, {@code requeridoSi}) mientras el usuario escribe.
 */
public final class FormularioVistas {

    private FormularioVistas() { }

    /** Campo del esquema con su valor guardado y su estado calculado. */
    public record CampoVista(UUID id, String clave, String etiqueta, String ayuda, TipoCampo tipo, boolean requerido,
                             boolean requeridoEfectivo, boolean visible, JsonNode requeridoSi, JsonNode visibleSi,
                             JsonNode opciones, String unidad, BigDecimal minNum, BigDecimal maxNum,
                             ReglaFecha reglaFecha, String reglaFechaRef, String monedaCampo, boolean aValidar,
                             Object valor) { }

    public record SeccionVista(String codigo, String titulo, int orden, List<CampoVista> campos) { }

    /** Requisito del expediente (documental o de verificacion) con su aplicabilidad recalculada. */
    public record RequisitoVista(UUID requisitoId, String codigo, String nombre, String tipo, boolean obligatorio,
                                 boolean aplica, EstadoRequisito estado, String observacion, String campoClave,
                                 String tipoDocumento, boolean exigeVigencia, JsonNode aplicaSi, String entidad,
                                 List<String> parametrosCampos, String ancla) { }

    /** Dato que falta para remitir: un campo del formulario o un requisito documental / de verificacion. */
    public record Faltante(String tipo, String clave, String etiqueta, String seccion, UUID requisitoId, String ancla) { }

    public record ModalidadInfo(short id, String codigo, String nombre, boolean esResidencia) { }

    /** Version del formulario del catalogo fijada al abrir el expediente (con su fuente: no es interpretacion legal). */
    public record FormularioFijado(UUID id, int numero, String fuente, LocalDate fechaRevision, boolean aValidar) { }

    /** Version del expediente en edicion: {@code revision} es la que debe enviarse al guardar (HU-031). */
    public record VersionInfo(UUID id, int numero, EstadoVersion estado, int revision, int datosRevision) { }

    public record FormularioVista(UUID expedienteId, String codigo, ModalidadInfo modalidad, FormularioFijado formulario,
                                  VersionInfo version, boolean editable, List<SeccionVista> secciones,
                                  List<RequisitoVista> requisitos, List<Faltante> faltantes, Map<String, Object> datos,
                                  List<String> descartados) { }

    /** Resultado de validar sin guardar (FRM-03): errores por campo y faltantes de campos. */
    public record ValidacionVista(boolean valido, List<MotorFormulario.Error> errores, List<Faltante> faltantes,
                                  List<String> descartados) { }

    /** Version del expediente (FRM-05): origen de subsanacion y fechas de remision / aprobacion. */
    public record VersionResumen(UUID id, int numero, EstadoVersion estado, UUID origenVersionId, Integer origenNumero,
                                 boolean actual, OffsetDateTime creadaEn, OffsetDateTime remitidaEn,
                                 OffsetDateTime aprobadaEn, int datosRevision, int revision) { }
}
