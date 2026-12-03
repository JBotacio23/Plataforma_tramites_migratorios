package pa.tramites.portal.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.multipart.MultipartFile;
import pa.tramites.portal.seguridad.Nivel;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.PermisoMatriz;
import pa.tramites.portal.seguridad.Rol;

/**
 * HU-146: lo que el contrato dice de cada operacion ademas de sus entradas: quien puede usarla, que errores devuelve
 * y que efecto tiene en los estados. Los permisos salen de las anotaciones y de la matriz; los errores de negocio, de
 * {@code contrato/errores.json} (generado desde el codigo); los estados, de {@code contrato/estados.json}. La suite de
 * pruebas falla si el servidor devuelve un error que aqui no esta declarado.
 */
public final class ContratoApi {

    /** Descripcion contractual de una operacion. {@code errores}: codigo estable → estados HTTP con que se responde. */
    public record Operacion(String permisos, List<String> roles, String estados, Integer exito,
                            Map<String, Set<Integer>> errores) { }

    private static final String PUBLICA = "publica";
    private static final String PENDIENTE = "pendiente";
    private static final String SESION = "sesion";
    private static final Pattern PERMISO = Pattern.compile("@perm\\.(puede|pleno)\\('([A-Z_]+)'\\)");
    private static final Pattern CON_LIMITE = Pattern.compile(
            "^/api/v1/(auth/login|auth/2fa/(enrolar|activar|verificar|recuperar)"
                    + "|auth/recuperacion/(solicitar|restablecer)|invitaciones/[^/]+/aceptar)$");

    private final Map<String, List<String>> deNegocio = new LinkedHashMap<>();
    private final Map<String, JsonNode> notas = new LinkedHashMap<>();

    public ContratoApi() {
        JsonNode errores = leer("contrato/errores.json");
        errores.path("operaciones").properties().forEach(e -> {
            List<String> codigos = new ArrayList<>();
            e.getValue().forEach(c -> codigos.add(c.asText()));
            deNegocio.put(e.getKey(), codigos);
        });
        leer("contrato/estados.json").properties().forEach(e -> notas.put(e.getKey(), e.getValue()));
    }

    private static JsonNode leer(String ruta) {
        try (InputStream in = new ClassPathResource(ruta).getInputStream()) {
            return new ObjectMapper().readTree(in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException("Falta " + ruta, e);
        }
    }

    public static String clave(HandlerMethod h) {
        return h.getBeanType().getSimpleName() + "#" + h.getMethod().getName();
    }

    public boolean conoce(HandlerMethod h) {
        return deNegocio.containsKey(clave(h));
    }

    public Operacion de(HandlerMethod h) {
        String clave = clave(h);
        JsonNode nota = notas.get(clave);
        RequestMapping metodo = AnnotatedElementUtils.findMergedAnnotation(h.getMethod(), RequestMapping.class);
        RequestMapping base = AnnotatedElementUtils.findMergedAnnotation(h.getBeanType(), RequestMapping.class);
        boolean escribe = metodo != null && metodo.method().length > 0 && metodo.method()[0] != RequestMethod.GET;
        String ruta = primera(base) + primera(metodo);

        PreAuthorize pre = AnnotatedElementUtils.findMergedAnnotation(h.getMethod(), PreAuthorize.class);
        if (pre == null) {
            pre = AnnotatedElementUtils.findMergedAnnotation(h.getBeanType(), PreAuthorize.class);
        }
        String acceso = accesoDe(nota, pre, ruta);
        List<String> roles = new ArrayList<>();
        String permisos = describir(acceso, pre, roles);

        Map<String, Set<Integer>> errores = new TreeMap<>();
        deNegocio.getOrDefault(clave, List.of()).forEach(c -> declarar(errores, c));
        if (nota != null) {
            nota.path("errores").forEach(c -> declarar(errores, c.asText()));
        }
        comunes(errores, acceso, pre != null, escribe, ruta);
        entradas(h, errores);
        poner(errores, "ERROR_INTERNO", 500);

        String estados = nota != null && nota.has("estados") ? nota.path("estados").asText()
                : escribe ? "" : "Solo lectura: no cambia ningún estado.";
        Integer exito = nota != null && nota.has("exito") ? nota.path("exito").asInt() : null;
        return new Operacion(permisos, roles, estados, exito, errores);
    }

    /** Quien puede llamarla: lo declarado, o (sin anotacion) publica si la declara SecurityConfig y si no, una sesion. */
    private static String accesoDe(JsonNode nota, PreAuthorize pre, String ruta) {
        String declarado = nota != null && nota.has("permiso") ? nota.path("permiso").asText() : "";
        if (!declarado.isEmpty() || pre != null) {
            return declarado;
        }
        return ruta.matches("^/api/v1/auth/(login|recuperacion/.*)$") ? PUBLICA : SESION;
    }

    /** Errores que dependen de la forma de la operacion y no de su logica de negocio. */
    private static void comunes(Map<String, Set<Integer>> errores, String acceso, boolean conPermiso, boolean escribe,
                                String ruta) {
        if (!PUBLICA.equals(acceso) && !PENDIENTE.equals(acceso)) {
            poner(errores, "NO_AUTENTICADO", 401);
            poner(errores, "ENROLAMIENTO_2FA_REQUERIDO", 403);
            poner(errores, "SEGUNDO_FACTOR_REQUERIDO", 403);
        }
        if (conPermiso) {
            poner(errores, "PROHIBIDO", 403);
        }
        if (escribe) {
            poner(errores, "CSRF_INVALIDO", 403);
            poner(errores, "DUPLICADO", 409);
            poner(errores, "DATOS_INVALIDOS", 422);
            poner(errores, "VINCULO_ENTRE_BUFETES", 422);
        }
        if (CON_LIMITE.matcher(ruta.replaceAll("\\{[^}]+}", "x")).matches()) {
            poner(errores, "LIMITE_EXCEDIDO", 429);
        }
    }

    /** Anota un par {@code CODIGO:estado}. */
    private static void declarar(Map<String, Set<Integer>> errores, String par) {
        int corte = par.indexOf(':');
        poner(errores, par.substring(0, corte), Integer.parseInt(par.substring(corte + 1)));
    }

    private static void poner(Map<String, Set<Integer>> errores, String codigo, int estado) {
        errores.computeIfAbsent(codigo, c -> new TreeSet<>()).add(estado);
    }

    private static void entradas(HandlerMethod h, Map<String, Set<Integer>> errores) {
        for (MethodParameter p : h.getMethodParameters()) {
            if (p.hasParameterAnnotation(RequestBody.class)) {
                poner(errores, "CUERPO_INVALIDO", 400);
                poner(errores, "VALIDACION", 422);
                poner(errores, "TIPO_NO_ADMITIDO", 415);
            }
            parametros(p, errores);
            if (p.hasParameterAnnotation(RequestPart.class) || MultipartFile.class.isAssignableFrom(p.getParameterType())) {
                poner(errores, "ARCHIVO_REQUERIDO", 422);
                poner(errores, "ARCHIVO_DEMASIADO_GRANDE", 413);
                poner(errores, "MULTIPART_INVALIDO", 400);
                poner(errores, "TIPO_NO_ADMITIDO", 415);
            }
        }
    }

    private static void parametros(MethodParameter p, Map<String, Set<Integer>> errores) {
        if (p.hasParameterAnnotation(RequestParam.class) || p.hasParameterAnnotation(PathVariable.class)
                || p.hasParameterAnnotation(RequestHeader.class)) {
            poner(errores, "PARAMETRO_INVALIDO", 400);
            poner(errores, "VALIDACION", 422);
        }
        if (p.hasParameterAnnotation(PathVariable.class)) {
            poner(errores, "NO_ENCONTRADO", 404);
        }
    }

    private static String primera(RequestMapping m) {
        return m == null || m.path().length == 0 ? "" : m.path()[0];
    }

    private static String describir(String acceso, PreAuthorize pre, List<String> roles) {
        String fija = switch (acceso) {
            case PUBLICA -> "Pública: no requiere sesión.";
            case PENDIENTE -> "Estado pendiente: clave ya verificada y segundo factor por superar. No requiere sesión abierta.";
            case SESION -> "Cualquier cuenta con sesión abierta, sobre sus propios datos o lo que su relación permita.";
            default -> null;
        };
        if (fija != null) {
            return fija;
        }
        if (pre == null) {
            throw new IllegalStateException("Operación sin permiso declarado ni anotación");
        }
        if (pre.value().contains("hasRole('PROVEEDOR')")) {
            roles.add(Rol.PROVEEDOR.name());
            return "Solo el proveedor de la plataforma.";
        }
        return porMatriz(pre, roles);
    }

    /** Roles que la matriz habilita para el permiso (nivel pleno si {@code pleno}); los suma a {@code roles}. */
    private static List<String> rolesConAcceso(Permiso permiso, boolean pleno, List<String> roles) {
        List<String> con = new ArrayList<>();
        for (Rol rol : PermisoMatriz.ROLES) {
            Nivel n = PermisoMatriz.nivel(rol, permiso);
            if (pleno ? n == Nivel.P : n != Nivel.N) {
                con.add(rol.name() + " (" + n.name() + ")");
                if (!roles.contains(rol.name())) {
                    roles.add(rol.name());
                }
            }
        }
        return con;
    }

    /** Roles que otorga la matriz para cada permiso de la regla {@code @perm.puede(..)} / {@code @perm.pleno(..)}. */
    private static String porMatriz(PreAuthorize pre, List<String> roles) {
        Matcher m = PERMISO.matcher(pre.value());
        List<String> partes = new ArrayList<>();
        while (m.find()) {
            boolean pleno = "pleno".equals(m.group(1));
            Permiso permiso = Permiso.valueOf(m.group(2));
            List<String> con = rolesConAcceso(permiso, pleno, roles);
            partes.add("«" + permiso.operacion() + "»" + (pleno ? " con nivel pleno" : "") + ": "
                    + String.join(", ", con));
        }
        if (partes.isEmpty()) {
            throw new IllegalStateException("Regla de permiso no reconocida por el contrato: " + pre.value());
        }
        return String.join("; o ", partes) + ". Además se comprueba la relación con el cliente o expediente: lo ajeno "
                + "responde 404.";
    }
}
