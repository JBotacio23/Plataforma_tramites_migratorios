package pa.tramites.portal.catalogo.dominio;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Vistas de lectura del catalogo de tramites (CAT-01..06). Toda la configuracion es del proveedor y esta marcada
 * "A validar" mientras no se cargue la fuente oficial: NO es interpretacion legal (HU-044).
 */
public final class CatalogoVistas {

    private CatalogoVistas() { }

    /**
     * Modalidad con su estado de publicacion. {@code creable}: nucleo, activa y con version PUBLICADA (las ampliaciones
     * son visibles pero no se pueden abrir, F4). {@code insignias}: A_VALIDAR y/o AMPLIACION.
     */
    public record Modalidad(short id, String codigo, String nombre, String descripcion, AlcanceModalidad alcance,
                            boolean esResidencia, int orden, boolean activa, boolean creable, boolean aValidar,
                            List<String> insignias, UUID versionPublicadaId, Integer versionPublicadaNumero) { }

    /** Cabecera de una version del formulario con su fuente oficial y fecha de revision. */
    public record Version(UUID id, short modalidadId, int numero, EstadoFormulario estado, String fuente,
                          String fuenteUrl, LocalDate fechaRevision, String aprobador, boolean aValidar,
                          OffsetDateTime publicadaEn, String notas) { }

    /** Requisito documental o de verificacion, con la fuente y fecha de su version. */
    public record Requisito(UUID id, String codigo, String nombre, TipoRequisito tipo, boolean obligatorio,
                            JsonNode aplicaSi, String campoClave, String tipoDocumento, String tipoDocumentoNombre,
                            boolean exigeVigencia, String entidad, TipoVerificacion verificacionTipo,
                            List<String> parametrosCampos, boolean aValidar, int orden, String fuente,
                            LocalDate fechaRevision) { }

    /** Campo del formulario con sus condiciones y validaciones declarativas. */
    public record Campo(UUID id, String clave, String etiqueta, String ayuda, TipoCampo tipo, boolean requerido,
                        JsonNode requeridoSi, JsonNode visibleSi, JsonNode opciones, String unidad, BigDecimal minNum,
                        BigDecimal maxNum, ReglaFecha reglaFecha, String reglaFechaRef, String monedaCampo, int orden,
                        boolean aValidar) { }

    /** Seccion con sus campos ordenados. */
    public record Seccion(UUID id, String codigo, String titulo, int orden, List<Campo> campos) { }

    /** Esquema completo de una version (CAT-03). */
    public record Formulario(Version version, Modalidad modalidad, List<Seccion> secciones, List<Requisito> requisitos) { }

    /** Detalle de modalidad (CAT-02): version vigente y requisitos con fuente y fecha, o "A validar". */
    public record DetalleModalidad(Modalidad modalidad, Version version, List<Requisito> requisitos, String aviso) { }

    /** Entrada de la bitacora de cambios del catalogo (CAT-11). */
    public record Cambio(UUID id, UUID versionId, UUID proveedorId, AccionCatalogo accion, JsonNode detalle,
                         String fuente, LocalDate fechaRevision, String aprobador, OffsetDateTime creadoEn) { }

    /** Nacionalidad del catalogo (CAT-04). */
    public record Nacionalidad(short id, String iso3, String nombre) { }

    /** Tipo de documento y su vigencia configurada (CAT-05); nula mientras no se valide. */
    public record TipoDocumento(short id, String codigo, String nombre, boolean exigeVigencia, Short vigenciaMeses,
                                boolean aValidar) { }
}
