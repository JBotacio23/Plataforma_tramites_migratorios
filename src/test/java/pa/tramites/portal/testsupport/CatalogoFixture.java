package pa.tramites.portal.testsupport;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Modalidad de prueba PROPIA de cada test (id y codigo unicos) con una version publicada, para ejercitar la consola del
 * proveedor sin tocar las siete modalidades sembradas que usan las demas pruebas.
 */
public final class CatalogoFixture {

    private static final AtomicInteger IDS = new AtomicInteger(1000);

    private CatalogoFixture() { }

    /** Crea la modalidad de nucleo con la version 1 PUBLICADA (con una seccion, un campo y un requisito). */
    public static short modalidadPublicada(String prefijo) {
        short id = (short) IDS.incrementAndGet();
        Escenario.ejecutar("INSERT INTO catalogo.modalidad (modalidad_id, codigo, nombre, alcance, es_residencia, orden, activa) "
                + "VALUES (?, ?, ?, 'NUCLEO', true, 99, true)", id, prefijo + "_" + id, "Modalidad de prueba " + prefijo);
        UUID version = (UUID) Escenario.escalar("INSERT INTO catalogo.formulario_version (modalidad_id, numero, estado, fuente, "
                + "fecha_revision, aprobador, a_validar) VALUES (?, 1, 'BORRADOR_A_VALIDAR', 'Fuente v1', DATE '2026-01-15', "
                + "'Aprobador v1', true) RETURNING formulario_version_id", id);
        Escenario.ejecutar("INSERT INTO catalogo.formulario_seccion (formulario_version_id, codigo, titulo, orden) "
                + "VALUES (?, 'COMUN', 'Datos', 1)", version);
        Escenario.ejecutar("INSERT INTO catalogo.formulario_campo (formulario_version_id, seccion_id, clave, etiqueta, tipo, "
                + "requerido, orden) SELECT ?, seccion_id, 'nombres', 'Nombres', 'TEXTO', true, 1 "
                + "FROM catalogo.formulario_seccion WHERE formulario_version_id = ?", version, version);
        Escenario.ejecutar("INSERT INTO catalogo.requisito_def (formulario_version_id, codigo, nombre, tipo, tipo_documento_id, "
                + "orden) VALUES (?, 'DOC_PAS', 'Pasaporte', 'DOCUMENTO', 1, 1)", version);
        Escenario.ejecutar("UPDATE catalogo.formulario_version SET estado = 'PUBLICADA', publicada_en = now() "
                + "WHERE formulario_version_id = ?", version);
        return id;
    }

    public static UUID versionPublicada(short modalidad) {
        return (UUID) Escenario.escalar("SELECT formulario_version_id FROM catalogo.formulario_version "
                + "WHERE modalidad_id = ? AND estado = 'PUBLICADA'", modalidad);
    }

    /** Edicion completa valida (2 campos, 1 requisito documental y 1 verificacion). */
    public static Map<String, Object> edicionValida(String fuente) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("fuente", fuente);
        e.put("fuenteUrl", "https://fuente.invalid/ficha");
        e.put("fechaRevision", "2026-10-01");
        e.put("aprobador", "Revisor del proveedor");
        e.put("notas", "Version de prueba");
        e.put("aValidar", false);
        e.put("secciones", List.of(Map.of("codigo", "COMUN", "titulo", "Datos", "orden", 1)));
        e.put("campos", List.of(
                Map.of("seccion", "COMUN", "clave", "nombres", "etiqueta", "Nombres", "tipo", "TEXTO", "requerido", true, "orden", 1),
                Map.of("seccion", "COMUN", "clave", "documento_pareja", "etiqueta", "Documento de la pareja", "tipo", "TEXTO",
                        "requerido", true, "orden", 2)));
        e.put("requisitos", List.of(
                Map.of("codigo", "DOC_PAS", "nombre", "Pasaporte", "tipo", "DOCUMENTO", "obligatorio", true,
                        "tipoDocumento", "PASAPORTE", "exigeVigencia", true, "orden", 1),
                Map.of("codigo", "VER_TE", "nombre", "Identidad ante el TE", "tipo", "VERIFICACION", "obligatorio", true,
                        "entidad", "TE", "verificacionTipo", "IDENTIDAD", "parametrosCampos", List.of("documento_pareja"),
                        "orden", 2)));
        return e;
    }
}
