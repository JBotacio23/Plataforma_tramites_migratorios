package pa.tramites.portal.formularios;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Campo;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Requisito;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Seccion;
import pa.tramites.portal.catalogo.dominio.ReglaFecha;
import pa.tramites.portal.catalogo.dominio.TipoCampo;
import pa.tramites.portal.catalogo.dominio.TipoRequisito;
import pa.tramites.portal.formularios.dominio.CondicionEvaluador;
import pa.tramites.portal.formularios.dominio.MotorFormulario;
import pa.tramites.portal.formularios.dominio.MotorFormulario.Resultado;

/**
 * Motor del formulario (HU-045..055) y evaluador de condiciones SIN base de datos: visibilidad y obligatoriedad
 * condicionales (JSON-logic restringido, sin eval), validacion de fechas y numeros, descarte de campos ocultos y
 * aplicabilidad de requisitos.
 */
@Tag("HU-051")
@Tag("HU-052")
@Tag("HU-053")
@Tag("HU-054")
class MotorFormularioTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final LocalDate HOY = LocalDate.of(2026, 10, 20);
    private static final Set<String> PAISES = Set.of("COL", "PAN", "ESP");

    private static JsonNode json(String texto) {
        try {
            return MAPPER.readTree(texto);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Campo campo(String clave, TipoCampo tipo, boolean requerido, int orden, String requeridoSi, String visibleSi,
                               String opciones, BigDecimal min, BigDecimal max, ReglaFecha regla, String ref) {
        return new Campo(UUID.randomUUID(), clave, "Etiqueta " + clave, null, tipo, requerido,
                requeridoSi == null ? null : json(requeridoSi), visibleSi == null ? null : json(visibleSi),
                opciones == null ? null : json(opciones), null, min, max, regla, ref, null, orden, true);
    }

    private static Campo simple(String clave, TipoCampo tipo, boolean requerido, int orden) {
        return campo(clave, tipo, requerido, orden, null, null, null, null, null, null, null);
    }

    private static Seccion seccion(Campo... campos) {
        return new Seccion(UUID.randomUUID(), "S", "Seccion", 1, List.of(campos));
    }

    private static Resultado evaluar(Seccion s, Map<String, Object> entrada) {
        return MotorFormulario.evaluar(List.of(s), List.of(), entrada, HOY, PAISES);
    }

    private static Map<String, Object> mapa(Object... pares) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) {
            m.put((String) pares[i], pares[i + 1]);
        }
        return m;
    }

    @Test
    void condicionesRestringidasEvaluanHojasYCompuestas() {
        Map<String, Object> datos = mapa("opcion", "A", "monto", 150, "lista", List.of("x", "y"), "vacio", "  ");
        assertThat(CondicionEvaluador.evaluar(null, datos)).as("sin condicion = verdadera").isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"opcion\",\"op\":\"EQ\",\"valor\":\"A\"}"), datos)).isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"opcion\",\"op\":\"NE\",\"valor\":\"A\"}"), datos)).isFalse();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"opcion\",\"op\":\"IN\",\"valor\":[\"B\",\"A\"]}"), datos)).isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"opcion\",\"op\":\"NOT_IN\",\"valor\":[\"B\"]}"), datos)).isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"monto\",\"op\":\"GT\",\"valor\":100}"), datos)).isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"monto\",\"op\":\"GTE\",\"valor\":150}"), datos)).isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"monto\",\"op\":\"LT\",\"valor\":150}"), datos)).isFalse();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"monto\",\"op\":\"LTE\",\"valor\":150}"), datos)).isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"lista\",\"op\":\"CONTIENE\",\"valor\":\"y\"}"), datos)).isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"vacio\",\"op\":\"VACIO\"}"), datos)).isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"opcion\",\"op\":\"NO_VACIO\"}"), datos)).isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"todos\":[{\"campo\":\"opcion\",\"op\":\"EQ\",\"valor\":\"A\"},"
                + "{\"campo\":\"monto\",\"op\":\"GT\",\"valor\":1}]}"), datos)).isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"alguno\":[{\"campo\":\"opcion\",\"op\":\"EQ\",\"valor\":\"Z\"},"
                + "{\"campo\":\"monto\",\"op\":\"EQ\",\"valor\":150}]}"), datos)).isTrue();
        assertThat(CondicionEvaluador.evaluar(json("{\"no\":{\"campo\":\"opcion\",\"op\":\"EQ\",\"valor\":\"A\"}}"), datos)).isFalse();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"flag\",\"op\":\"EQ\",\"valor\":true}"), mapa("flag", true))).isTrue();
    }

    @Test
    void condicionMalFormadaEsFalsaYNuncaSeEjecutaCodigo() {
        Map<String, Object> datos = mapa("a", "1");
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"a\",\"op\":\"EVAL\",\"valor\":\"1\"}"), datos)).isFalse();
        assertThat(CondicionEvaluador.evaluar(json("{\"script\":\"java.lang.Runtime.exec('calc')\"}"), datos)).isFalse();
        assertThat(CondicionEvaluador.evaluar(json("\"texto\""), datos)).isFalse();
        assertThat(CondicionEvaluador.evaluar(json("{\"todos\":[]}"), datos)).isFalse();
        assertThat(CondicionEvaluador.evaluar(json("{\"campo\":\"a\",\"op\":\"IN\",\"valor\":\"no-lista\"}"), datos)).isFalse();
    }

    @Test
    void camposCondicionalesAparecenYSeVuelvenObligatoriosYLosOcultosSeDescartan() {
        String cond = "{\"campo\":\"opcion\",\"op\":\"EQ\",\"valor\":\"DEP\"}";
        Seccion s = seccion(
                campo("opcion", TipoCampo.SELECCION, true, 1, null, null,
                        "[{\"valor\":\"DEP\",\"etiqueta\":\"D\"},{\"valor\":\"OTRA\",\"etiqueta\":\"O\"}]", null, null, null, null),
                campo("banco", TipoCampo.TEXTO, false, 2, cond, cond, null, null, null, null, null));
        Resultado conDeposito = evaluar(s, mapa("opcion", "DEP"));
        assertThat(conDeposito.estados().get("banco").visible()).isTrue();
        assertThat(conDeposito.estados().get("banco").requerido()).isTrue();
        assertThat(conDeposito.faltantes()).extracting(MotorFormulario.FaltanteCampo::clave).containsExactly("banco");
        Resultado otra = evaluar(s, mapa("opcion", "OTRA", "banco", "Banco X"));
        assertThat(otra.estados().get("banco").visible()).isFalse();
        assertThat(otra.estados().get("banco").requerido()).isFalse();
        assertThat(otra.datos()).containsOnlyKeys("opcion");
        assertThat(otra.descartados()).containsExactly("banco");
        assertThat(otra.faltantes()).isEmpty();
        assertThat(otra.errores()).isEmpty();
    }

    @Test
    void camposEncadenadosSeEvaluanAPuntoFijo() {
        String ca = "{\"campo\":\"a\",\"op\":\"EQ\",\"valor\":\"si\"}";
        String cb = "{\"campo\":\"b\",\"op\":\"EQ\",\"valor\":\"si\"}";
        Seccion s = seccion(simple("a", TipoCampo.TEXTO, false, 1),
                campo("b", TipoCampo.TEXTO, false, 2, null, ca, null, null, null, null, null),
                campo("c", TipoCampo.TEXTO, false, 3, null, cb, null, null, null, null, null));
        Resultado r = evaluar(s, mapa("a", "no", "b", "si", "c", "dato"));
        assertThat(r.estados().get("b").visible()).isFalse();
        assertThat(r.estados().get("c").visible()).as("c depende de b, que quedo oculto").isFalse();
        assertThat(r.datos()).containsOnlyKeys("a");
        assertThat(r.descartados()).containsExactlyInAnyOrder("b", "c");
    }

    @Test
    void fechasInvalidasSeRechazanConSuMensaje() {
        Seccion s = seccion(
                campo("nac", TipoCampo.FECHA, false, 1, null, null, null, null, null, ReglaFecha.NO_FUTURA, null),
                campo("vence", TipoCampo.FECHA, false, 2, null, null, null, null, null, ReglaFecha.FUTURA, null),
                campo("entrada", TipoCampo.FECHA, false, 3, null, null, null, null, null, ReglaFecha.HOY_O_FUTURA, null),
                campo("inicio", TipoCampo.FECHA, false, 4, null, null, null, null, null, null, null),
                campo("fin", TipoCampo.FECHA, false, 5, null, null, null, null, null, ReglaFecha.NO_ANTERIOR_A_CAMPO, "inicio"));
        Resultado r = evaluar(s, mapa("nac", "2026-02-30", "vence", "2026-10-20", "entrada", "2026-10-19",
                "inicio", "2026-05-01", "fin", "2026-04-30"));
        assertThat(r.errores()).extracting(MotorFormulario.Error::campo).containsExactlyInAnyOrder("nac", "vence", "entrada", "fin");
        assertThat(r.errores()).filteredOn(e -> e.campo().equals("nac")).extracting(MotorFormulario.Error::mensaje)
                .first().asString().contains("no válida");
        Resultado texto = evaluar(s, mapa("nac", "ayer"));
        assertThat(texto.errores()).hasSize(1);
        Resultado futura = evaluar(s, mapa("nac", "2027-01-01"));
        assertThat(futura.errores().get(0).mensaje()).contains("futura");
        Resultado anio = evaluar(s, mapa("nac", "1800-01-01"));
        assertThat(anio.errores()).hasSize(1);
        Resultado bien = evaluar(s, mapa("nac", "1990-05-05", "vence", "2026-10-21", "entrada", "2026-10-20",
                "inicio", "2026-05-01", "fin", "2026-05-01"));
        assertThat(bien.errores()).isEmpty();
        assertThat(bien.datos()).containsEntry("nac", "1990-05-05");
    }

    @Test
    void sinHoySeOmitenLasReglasRelativasPeroNoElFormato() {
        Seccion s = seccion(campo("vence", TipoCampo.FECHA, false, 1, null, null, null, null, null, ReglaFecha.FUTURA, null));
        Resultado r = MotorFormulario.evaluar(List.of(s), List.of(), mapa("vence", "2020-01-01"), null, PAISES);
        assertThat(r.errores()).isEmpty();
        Resultado malo = MotorFormulario.evaluar(List.of(s), List.of(), mapa("vence", "no-es-fecha"), null, PAISES);
        assertThat(malo.errores()).hasSize(1);
    }

    @Test
    void numerosYMonedaValidanTipoRangoYDecimales() {
        Seccion s = seccion(
                campo("meses", TipoCampo.NUMERO, false, 1, null, null, null, new BigDecimal("1"), new BigDecimal("120"), null, null),
                campo("monto", TipoCampo.MONEDA, false, 2, null, null, null, new BigDecimal("0.01"), null, null, null));
        assertThat(evaluar(s, mapa("meses", "abc")).errores()).hasSize(1);
        assertThat(evaluar(s, mapa("meses", 0)).errores().get(0).mensaje()).contains("mayor o igual a 1");
        assertThat(evaluar(s, mapa("meses", 121)).errores().get(0).mensaje()).contains("menor o igual a 120");
        assertThat(evaluar(s, mapa("meses", "1e5")).errores()).as("notacion cientifica no admitida").hasSize(1);
        assertThat(evaluar(s, mapa("meses", true)).errores()).hasSize(1);
        assertThat(evaluar(s, mapa("monto", "-5")).errores()).hasSize(1);
        assertThat(evaluar(s, mapa("monto", "10.123")).errores().get(0).mensaje()).contains("dos decimales");
        assertThat(evaluar(s, mapa("monto", 0)).errores()).as("minimo 0.01").hasSize(1);
        assertThat(evaluar(s, mapa("monto", "99999999999999999999")).errores()).hasSize(1);
        Resultado ok = evaluar(s, mapa("meses", "12", "monto", "1500.50"));
        assertThat(ok.errores()).isEmpty();
        assertThat(ok.datos().get("meses")).isEqualTo(12L);
        assertThat(ok.datos().get("monto")).isEqualTo(new BigDecimal("1500.5"));
    }

    @Test
    void otrosTiposValidanOpcionesPaisTelefonoCorreoBooleanoYTexto() {
        Seccion s = seccion(
                campo("tipo", TipoCampo.SELECCION, false, 1, null, null, "[{\"valor\":\"A\"},{\"valor\":\"B\"}]", null, null, null, null),
                campo("multi", TipoCampo.MULTISELECCION, false, 2, null, null, "[{\"valor\":\"A\"},{\"valor\":\"B\"}]", null, null, null, null),
                simple("pais", TipoCampo.PAIS, false, 3), simple("tel", TipoCampo.TELEFONO, false, 4),
                simple("mail", TipoCampo.EMAIL, false, 5), simple("ok", TipoCampo.BOOLEANO, false, 6),
                simple("txt", TipoCampo.TEXTO, false, 7), simple("largo", TipoCampo.TEXTO_LARGO, false, 8));
        assertThat(evaluar(s, mapa("tipo", "Z")).errores()).hasSize(1);
        assertThat(evaluar(s, mapa("multi", List.of("A", "Z"))).errores()).hasSize(1);
        assertThat(evaluar(s, mapa("multi", "A")).errores()).hasSize(1);
        assertThat(evaluar(s, mapa("pais", "XXX")).errores()).hasSize(1);
        assertThat(evaluar(s, mapa("tel", "abc")).errores()).hasSize(1);
        assertThat(evaluar(s, mapa("mail", "sin-arroba")).errores()).hasSize(1);
        assertThat(evaluar(s, mapa("ok", "quizas")).errores()).hasSize(1);
        assertThat(evaluar(s, mapa("txt", "a".repeat(301))).errores()).hasSize(1);
        assertThat(evaluar(s, mapa("txt", "linea\nnueva")).errores()).as("TEXTO es de una sola linea").hasSize(1);
        assertThat(evaluar(s, mapa("largo", "linea\nnueva")).errores()).isEmpty();
        assertThat(evaluar(s, mapa("largo", "x\u0007y")).errores()).as("controles no permitidos").hasSize(1);
        assertThat(evaluar(s, mapa("desconocido", "x")).errores()).extracting(MotorFormulario.Error::campo).containsExactly("desconocido");
        Resultado ok = evaluar(s, mapa("tipo", "A", "multi", List.of("A", "B", "A"), "pais", "col", "tel", "+507 6000-0000",
                "mail", "a@b.co", "ok", "true", "txt", "  hola  "));
        assertThat(ok.errores()).isEmpty();
        assertThat(ok.datos()).containsEntry("pais", "COL").containsEntry("ok", true).containsEntry("txt", "hola");
        assertThat(ok.datos().get("multi")).isEqualTo(List.of("A", "B"));
    }

    @Test
    void requisitosAplicanSegunLasRespuestasYLosVaciosCuentanComoAusentes() {
        String cond = "{\"campo\":\"opcion\",\"op\":\"EQ\",\"valor\":\"DEP\"}";
        Seccion s = seccion(simple("opcion", TipoCampo.TEXTO, false, 1));
        UUID siempre = UUID.randomUUID();
        UUID condicionado = UUID.randomUUID();
        List<Requisito> reqs = new ArrayList<>();
        reqs.add(new Requisito(siempre, "R1", "Siempre", TipoRequisito.DOCUMENTO, true, null, null, "PASAPORTE", "Pasaporte",
                true, null, null, null, true, 1, "f", HOY));
        reqs.add(new Requisito(condicionado, "R2", "Condicionado", TipoRequisito.DOCUMENTO, true, json(cond), null, "OTRO",
                "Otro", false, null, null, null, true, 2, "f", HOY));
        Resultado con = MotorFormulario.evaluar(List.of(s), reqs, mapa("opcion", "DEP"), HOY, PAISES);
        assertThat(con.aplica()).containsEntry(siempre, true).containsEntry(condicionado, true);
        Resultado sin = MotorFormulario.evaluar(List.of(s), reqs, mapa("opcion", "  "), HOY, PAISES);
        assertThat(sin.aplica()).containsEntry(siempre, true).containsEntry(condicionado, false);
        assertThat(sin.datos()).isEmpty();
    }
}
