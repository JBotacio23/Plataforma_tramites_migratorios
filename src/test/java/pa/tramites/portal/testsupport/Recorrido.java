package pa.tramites.portal.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/**
 * Recorrido MATRIMONIO por la API (como lo haria el frontend): cliente, expediente, poder, autorizacion, formulario,
 * adjuntos y comprobaciones. Cada metodo falla con el cuerpo de la respuesta si algo no es el codigo esperado.
 */
public final class Recorrido {

    private static final AtomicLong CLAVES = new AtomicLong();

    public final BufetePrueba b;
    public final UUID cliente;
    public final UUID expediente;
    /** Poder del caso (si se registro). */
    public UUID poderId;
    public int poderRevision;

    private Recorrido(BufetePrueba b, UUID cliente, UUID expediente) {
        this.b = b;
        this.cliente = cliente;
        this.expediente = expediente;
    }

    /** Clave de idempotencia unica. */
    public static String clave() {
        return "prueba-" + UUID.randomUUID();
    }

    public static Map<String, String> con(String clave) {
        return Map.of("Idempotency-Key", clave);
    }

    /** Pone los tres conectores en el modo indicado (como el proveedor) con plazo y reintentos dados. */
    public static void conectores(ApiTestBase base, String modo, int timeoutMs, int maxIntentos, int limitePorMinuto) {
        Cuenta prov = base.escenario().crearProveedor("prov");
        ApiClient api = base.sesion(prov);
        for (String entidad : List.of("TE", "CSS", "RP")) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("modo", modo);
            c.put("vigenciaDias", 30);
            c.put("timeoutMs", timeoutMs);
            c.put("maxIntentos", maxIntentos);
            c.put("limitePorMinuto", limitePorMinuto);
            Resp r = api.put("/api/v1/proveedor/integraciones/" + entidad, c);
            if (r.status() != 200) {
                throw new IllegalStateException("Configurar conector: " + r.status() + " " + r.body());
            }
        }
    }


    /** Deja los conectores como los siembra V3 (sin conexion, valores por defecto): el catalogo es compartido por toda la suite. */
    public static void restaurarConectores() {
        Escenario.ejecutar("UPDATE catalogo.integracion_config SET modo = 'SIN_CONEXION', vigencia_dias = 30, timeout_ms = 8000, "
                + "max_intentos = 3, limite_por_minuto = 30, actualizado_por = NULL, secreto_ref = entidad_codigo || '_API_KEY'");
    }
    /** Abre un caso Matrimonio del abogado 1 con poder aprobado, autorizacion TE, formulario y los tres documentos. */
    public static Recorrido matrimonio(ApiTestBase base, BufetePrueba b, String docConyuge, String fechaMatrimonio) {
        return matrimonio(base, b, docConyuge, fechaMatrimonio, true);
    }

    /** Como {@link #matrimonio(ApiTestBase, BufetePrueba, String, String)}; {@code poderAprobado=false} deja el poder EN_REVISION. */
    public static Recorrido matrimonio(ApiTestBase base, BufetePrueba b, String docConyuge, String fechaMatrimonio,
                                       boolean poderAprobado) {
        UUID cliente = BufetePrueba.cliente(b.api1, "Cliente", "Piloto " + UUID.randomUUID().toString().substring(0, 4));
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.MATRIMONIO);
        Recorrido r = new Recorrido(b, cliente, exp);
        r.poder(poderAprobado);
        r.autorizacion("TE");
        r.formulario(docConyuge, fechaMatrimonio);
        r.documentos();
        return r;
    }

    /** Ficha academica (V17) con poder aprobado y autorizacion del TE; el formulario y el respaldo quedan pendientes. */
    public static Recorrido fichaAcademica(ApiTestBase base, BufetePrueba b) {
        UUID cliente = BufetePrueba.cliente(b.api1, "Cliente", "Ficha " + UUID.randomUUID().toString().substring(0, 4));
        UUID exp = BufetePrueba.expedienteId(b.api1, cliente, BufetePrueba.FICHA_ACADEMICA);
        Recorrido r = new Recorrido(b, cliente, exp);
        r.poder(true);
        r.autorizacion("TE");
        return r;
    }

    /** Registra el poder y, si se pide, lo aprueba un revisor independiente. */
    public JsonNode poder(boolean aprobar) {
        Resp reg = b.api1.post("/api/v1/clientes/" + cliente + "/poderes", Map.of("alcance", "Trámites migratorios",
                "facultades", List.of("PRESENTAR_SOLICITUD", "APORTAR_DOCUMENTOS"),
                "desde", BufetePrueba.hoy().minusDays(10).toString(), "referenciaDocumental", "REF-PRUEBA"));
        exigir(reg, 201);
        poderId = UUID.fromString(reg.json().path("id").asText());
        poderRevision = reg.json().path("revision").asInt();
        if (!aprobar) {
            return reg.json();
        }
        Resp dec = b.apiRevisor.post("/api/v1/poderes/" + poderId + "/decision", Map.of("decision", "APROBAR", "revision", poderRevision));
        exigir(dec, 200);
        poderRevision = dec.json().path("revision").asInt();
        return dec.json();
    }

    public Resp revocarPoder() {
        return b.api1.post("/api/v1/poderes/" + poderId + "/revocar", Map.of("motivo", "Prueba de revocación", "revision", poderRevision));
    }

    public JsonNode autorizacion(String... entidades) {
        String version = b.api1.get("/api/v1/privacidad/aviso-vigente").json().path("version").asText();
        Resp r = b.api1.post("/api/v1/clientes/" + cliente + "/autorizaciones-consulta", Map.of("finalidad", "Verificar identidad",
                "baseAplicable", "Consentimiento informado", "avisoVersion", version, "confirmaAviso", true,
                "entidades", List.of(entidades)));
        exigir(r, 201);
        return r.json();
    }

    public JsonNode formulario(String docConyuge, String fechaMatrimonio) {
        Map<String, Object> datos = FormularioPrueba.matrimonio();
        datos.put("conyuge_documento_id", docConyuge);
        datos.put("fecha_matrimonio", fechaMatrimonio);
        return FormularioPrueba.guardarOk(b.api1, expediente, datos);
    }

    public void documentos() {
        subir("DOC_PASAPORTE", Map.of("venceEn", LocalDate.now().plusYears(3).toString()));
        subir("DOC_CERT_MATRIMONIO", Map.of());
        subir("DOC_ANTECEDENTES", Map.of());
    }

    public JsonNode subir(String codigo, Map<String, String> campos) {
        UUID requisito = requisito(codigo);
        byte[] contenido = "DOC_CERT_MATRIMONIO".equals(codigo) ? Archivos.png() : Archivos.pdf();
        Resp r = b.api1.subir("/api/v1/expedientes/" + expediente + "/requisitos/" + requisito + "/adjuntos", campos,
                codigo.toLowerCase() + (contenido.length > 0 && "DOC_CERT_MATRIMONIO".equals(codigo) ? ".png" : ".pdf"), contenido);
        exigir(r, 201);
        return r.json();
    }

    /** Requisito (documental o de verificacion) de la version actual por su codigo. */
    public UUID requisito(String codigo) {
        JsonNode f = FormularioPrueba.ver(b.api1, expediente);
        for (JsonNode r : f.path("requisitos")) {
            if (codigo.equals(r.path("codigo").asText())) {
                return UUID.fromString(r.path("requisitoId").asText());
            }
        }
        throw new IllegalStateException("Sin requisito " + codigo);
    }

    public Resp comprobar(String codigo) {
        return comprobar(b.api1, codigo, clave());
    }

    public Resp comprobar(ApiClient api, String codigo, String clave) {
        return api.enviar("POST", "/api/v1/expedientes/" + expediente + "/verificaciones",
                Map.of("requisitoId", requisito(codigo).toString()), true, con(clave));
    }

    public JsonNode comprobarOk(String codigo) {
        Resp r = comprobar(codigo);
        exigir(r, 201);
        return r.json();
    }

    /** Asigna el revisor independiente y remite. */
    public Resp remitir() {
        asignarRevisor();
        return b.api1.enviar("POST", "/api/v1/expedientes/" + expediente + "/remitir",
                Map.of("revision", FormularioPrueba.revision(b.api1, expediente)), true, con(clave()));
    }

    public void asignarRevisor() {
        JsonNode d = b.api1.get("/api/v1/expedientes/" + expediente).json();
        if (d.has("revisor") && d.path("revisor").has("id")) {
            return;
        }
        exigir(b.api1.post("/api/v1/expedientes/" + expediente + "/revisor",
                Map.of("revisorId", b.revisor.id().toString(), "revision", d.path("revision").asInt())), 200);
    }

    public int revisionExpediente(ApiClient api) {
        return api.get("/api/v1/expedientes/" + expediente).json().path("revision").asInt();
    }

    /** Acepta todos los adjuntos activos (como el revisor). */
    public void aceptarTodo() {
        for (JsonNode req : b.apiRevisor.get("/api/v1/expedientes/" + expediente + "/adjuntos").json().path("requisitos")) {
            JsonNode adj = req.path("adjunto");
            if (!adj.isMissingNode() && adj.path("estado").asText().equals("EN_REVISION")) {
                exigir(b.apiRevisor.post("/api/v1/adjuntos/" + adj.path("id").asText() + "/aceptar", Map.of()), 200);
            }
        }
    }

    public Resp aprobar() {
        return b.apiRevisor.enviar("POST", "/api/v1/expedientes/" + expediente + "/aprobar",
                Map.of("revision", revisionExpediente(b.apiRevisor)), true, con(clave()));
    }

    /** Remite, acepta y aprueba (deja el caso LISTO_PARA_PRESENTAR). */
    public void aprobado() {
        exigir(remitir(), 200);
        aceptarTodo();
        exigir(aprobar(), 200);
    }

    public Resp actuar(String tipo, String fechaEfectiva, String fechaCita, String referencia, String detalle) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("tipo", tipo);
        if (fechaEfectiva != null) {
            c.put("fechaEfectiva", fechaEfectiva);
        }
        if (fechaCita != null) {
            c.put("fechaCita", fechaCita);
        }
        if (referencia != null) {
            c.put("referencia", referencia);
        }
        if (detalle != null) {
            c.put("detalle", detalle);
        }
        c.put("revision", revisionExpediente(b.api1));
        return b.api1.enviar("POST", "/api/v1/expedientes/" + expediente + "/actuaciones", c, true, con(clave()));
    }

    public static void exigir(Resp r, int esperado) {
        if (r.status() != esperado) {
            throw new IllegalStateException("Se esperaba " + esperado + " y fue " + r.status() + ": " + r.body());
        }
    }
}
