package pa.tramites.portal.formularios.dominio;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Campo;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Requisito;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Seccion;
import pa.tramites.portal.catalogo.dominio.ReglaFecha;
import pa.tramites.portal.formularios.dominio.ValidadorValor.Rechazo;

/**
 * Motor del formulario dinamico (HU-045..055): dado el esquema del catalogo y los valores enviados calcula, SIN efectos
 * secundarios, que campos son visibles y requeridos (condicionales a punto fijo), valida cada valor, descarta los
 * valores de campos que dejaron de ser visibles, determina que requisitos documentales aplican y lista los faltantes.
 * Un borrador incompleto es valido: lo que falta se informa como faltante, no como error (HU-054, 055).
 */
public final class MotorFormulario {

    /** Error de validacion de un campo (se rechaza el guardado completo). */
    public record Error(String campo, String mensaje) { }

    /** Estado calculado de un campo para los valores actuales. */
    public record EstadoCampo(boolean visible, boolean requerido, boolean lleno) { }

    /** Campo requerido y visible que aun no tiene valor. */
    public record FaltanteCampo(String clave, String etiqueta, String seccion) { }

    /**
     * Resultado de evaluar: {@code datos} normalizados y sin campos ocultos, {@code descartados} (claves enviadas que
     * dejaron de aplicar), estado por campo, errores, faltantes de campos y {@code aplica} por requisito del catalogo.
     */
    public record Resultado(Map<String, Object> datos, List<String> descartados, Map<String, EstadoCampo> estados,
                            List<Error> errores, List<FaltanteCampo> faltantes, Map<UUID, Boolean> aplica) { }

    private MotorFormulario() { }

    public static Resultado evaluar(List<Seccion> secciones, List<Requisito> requisitos, Map<String, Object> entrada,
                                    LocalDate hoy, Set<String> paises) {
        List<Campo> campos = secciones.stream().flatMap(s -> s.campos().stream()).toList();
        Map<String, String> seccionDe = new LinkedHashMap<>();
        secciones.forEach(s -> s.campos().forEach(c -> seccionDe.put(c.clave(), s.titulo())));
        List<Error> errores = new ArrayList<>();
        entrada.keySet().stream().filter(k -> !seccionDe.containsKey(k))
                .forEach(k -> errores.add(new Error(k, "El campo no existe en este formulario")));

        Map<String, Object> validos = new LinkedHashMap<>();
        Map<String, String> rechazados = new LinkedHashMap<>();
        normalizarTodo(campos, entrada, hoy, paises, validos, rechazados);
        Map<String, Boolean> visibles = visibilidad(campos, validos);

        Map<String, Object> datos = new LinkedHashMap<>();
        List<String> descartados = new ArrayList<>();
        for (Campo c : campos) {
            boolean enviado = validos.containsKey(c.clave()) || rechazados.containsKey(c.clave());
            if (!enviado) {
                continue;
            }
            if (!visibles.get(c.clave())) {
                descartados.add(c.clave());
            } else if (validos.containsKey(c.clave())) {
                datos.put(c.clave(), validos.get(c.clave()));
            }
        }
        for (Campo c : campos) {
            if (visibles.get(c.clave()) && rechazados.containsKey(c.clave())) {
                errores.add(new Error(c.clave(), rechazados.get(c.clave())));
            }
        }
        errores.addAll(erroresEntreCampos(campos, visibles, datos));

        Map<String, EstadoCampo> estados = new LinkedHashMap<>();
        List<FaltanteCampo> faltantes = new ArrayList<>();
        for (Campo c : campos) {
            boolean visible = visibles.get(c.clave());
            boolean requerido = visible && (c.requerido() || (CondicionEvaluador.tieneCondicion(c.requeridoSi())
                    && CondicionEvaluador.evaluar(c.requeridoSi(), datos)));
            boolean lleno = datos.containsKey(c.clave());
            estados.put(c.clave(), new EstadoCampo(visible, requerido, lleno));
            if (requerido && !lleno && !rechazados.containsKey(c.clave())) {
                faltantes.add(new FaltanteCampo(c.clave(), c.etiqueta(), seccionDe.get(c.clave())));
            }
        }
        Map<UUID, Boolean> aplica = new LinkedHashMap<>();
        for (Requisito r : requisitos) {
            aplica.put(r.id(), CondicionEvaluador.evaluar(r.aplicaSi(), datos));
        }
        return new Resultado(datos, descartados, estados, errores, faltantes, aplica);
    }

    private static void normalizarTodo(List<Campo> campos, Map<String, Object> entrada, LocalDate hoy, Set<String> paises,
                                       Map<String, Object> validos, Map<String, String> rechazados) {
        for (Campo c : campos) {
            Object bruto = entrada.get(c.clave());
            if (CondicionEvaluador.vacio(bruto)) {
                continue;
            }
            Object normalizado = ValidadorValor.normalizar(c, bruto, hoy, paises);
            if (normalizado instanceof Rechazo r) {
                rechazados.put(c.clave(), r.mensaje());
            } else {
                validos.put(c.clave(), normalizado);
            }
        }
    }

    /** Condicionales a punto fijo: un campo oculto no aporta valor a las condiciones de los demas. */
    private static Map<String, Boolean> visibilidad(List<Campo> campos, Map<String, Object> validos) {
        Map<String, Boolean> visibles = new LinkedHashMap<>();
        campos.forEach(c -> visibles.put(c.clave(), Boolean.TRUE));
        for (int pasada = 0; pasada <= campos.size(); pasada++) {
            Map<String, Object> vista = new LinkedHashMap<>();
            validos.forEach((k, v) -> {
                if (Boolean.TRUE.equals(visibles.get(k))) {
                    vista.put(k, v);
                }
            });
            boolean cambio = false;
            for (Campo c : campos) {
                boolean ahora = CondicionEvaluador.evaluar(c.visibleSi(), vista);
                if (ahora != visibles.get(c.clave())) {
                    visibles.put(c.clave(), ahora);
                    cambio = true;
                }
            }
            if (!cambio) {
                break;
            }
        }
        return visibles;
    }

    /** Fecha que no puede ser anterior a otro campo (NO_ANTERIOR_A_CAMPO). */
    private static List<Error> erroresEntreCampos(List<Campo> campos, Map<String, Boolean> visibles,
                                                  Map<String, Object> datos) {
        List<Error> errores = new ArrayList<>();
        for (Campo c : campos) {
            if (c.reglaFecha() != ReglaFecha.NO_ANTERIOR_A_CAMPO || !visibles.get(c.clave()) || c.reglaFechaRef() == null) {
                continue;
            }
            Object propia = datos.get(c.clave());
            Object referencia = datos.get(c.reglaFechaRef());
            if (propia instanceof String p && referencia instanceof String r
                    && LocalDate.parse(p).isBefore(LocalDate.parse(r))) {
                String etiqueta = campos.stream().filter(x -> x.clave().equals(c.reglaFechaRef())).findFirst()
                        .map(Campo::etiqueta).orElse(c.reglaFechaRef());
                errores.add(new Error(c.clave(), "No puede ser anterior a «" + etiqueta + "»"));
            }
        }
        return errores;
    }
}
