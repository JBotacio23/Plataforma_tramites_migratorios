package pa.tramites.portal.catalogo.dominio;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Cambios que el proveedor aplica a una version NO publicada (CAT-08). Los metadatos nulos se conservan; si
 * {@code secciones} viene informado, el contenido (secciones, campos y requisitos) se REEMPLAZA completo.
 */
public record Edicion(String fuente, String fuenteUrl, LocalDate fechaRevision, String aprobador, String notas,
                      Boolean aValidar, List<SeccionIn> secciones, List<CampoIn> campos, List<RequisitoIn> requisitos) {

    /** Seccion de entrada. */
    public record SeccionIn(String codigo, String titulo, int orden) { }

    /** Campo de entrada; {@code seccion} es el codigo de la seccion. */
    public record CampoIn(String seccion, String clave, String etiqueta, String ayuda, TipoCampo tipo, boolean requerido,
                          JsonNode requeridoSi, JsonNode visibleSi, JsonNode opciones, String unidad, BigDecimal minNum,
                          BigDecimal maxNum, ReglaFecha reglaFecha, String reglaFechaRef, String monedaCampo, int orden,
                          Boolean aValidar) { }

    /** Requisito de entrada; {@code tipoDocumento} es el codigo del tipo de documento del catalogo. */
    public record RequisitoIn(String codigo, String nombre, TipoRequisito tipo, boolean obligatorio, JsonNode aplicaSi,
                              String campoClave, String tipoDocumento, boolean exigeVigencia, EntidadExterna entidad,
                              TipoVerificacion verificacionTipo, List<String> parametrosCampos, Boolean aValidar,
                              int orden) { }

    /** True si la edicion reemplaza el contenido de la version. */
    public boolean reemplazaContenido() {
        return secciones != null;
    }
}
