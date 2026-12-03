package pa.tramites.portal.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.Escenario.Cuenta;

/**
 * Bufete de prueba completo (F3/F4): administrador, dos abogados con idoneidad vigente, un abogado revisor, un asistente
 * y un auditor, mas utilidades para crear clientes y expedientes POR LA API (como lo haria el frontend).
 */
public final class BufetePrueba {

    private static final AtomicLong SECUENCIA = new AtomicLong(1000);

    public static final short MATRIMONIO = 1;
    /** Modalidad de demostracion del Sprint 6 (V17). */
    public static final short FICHA_ACADEMICA = 8;
    public static final short PENSIONADO = 2;
    public static final short EDUCACION = 3;
    public static final short SOLVENCIA = 4;
    public static final short VISA_TURISTA = 5;
    public static final short DEPENDIENTE = 6;

    public final UUID id;
    public final Cuenta admin;
    public final Cuenta abg1;
    public final Cuenta abg2;
    public final Cuenta revisor;
    public final Cuenta asistente;
    public final Cuenta auditor;
    public final ApiClient apiAdmin;
    public final ApiClient api1;
    public final ApiClient api2;
    public final ApiClient apiRevisor;
    public final ApiClient apiAsistente;
    public final ApiClient apiAuditor;

    public BufetePrueba(ApiTestBase base, Escenario esc, String nombre) {
        this.id = esc.crearBufete(nombre + " " + UUID.randomUUID());
        this.admin = esc.crearMiembro(id, "admin", Rol.ADMINISTRADOR);
        this.abg1 = esc.crearMiembro(id, "abg1", Rol.ABOGADO);
        this.abg2 = esc.crearMiembro(id, "abg2", Rol.ABOGADO);
        this.revisor = esc.crearMiembro(id, "rev", Rol.ABOGADO, Rol.REVISOR);
        this.asistente = esc.crearMiembro(id, "asi", Rol.ASISTENTE);
        this.auditor = esc.crearMiembro(id, "aud", Rol.AUDITOR);
        for (Cuenta c : new Cuenta[] {abg1, abg2, revisor}) {
            darIdoneidad(c.id());
        }
        this.apiAdmin = base.sesion(admin);
        this.api1 = base.sesion(abg1);
        this.api2 = base.sesion(abg2);
        this.apiRevisor = base.sesion(revisor);
        this.apiAsistente = base.sesion(asistente);
        this.apiAuditor = base.sesion(auditor);
    }

    /** Registra una fuente de idoneidad vigente (las pruebas la tratan como el abogado ya acreditado). */
    public static void darIdoneidad(UUID miembro) {
        Escenario.ejecutar("UPDATE portal.miembro SET idoneidad_ref = 'IDONEIDAD-PRUEBA', "
                + "idoneidad_vigente_hasta = current_date + 365 WHERE usuario_id = ?", miembro);
    }

    /** Cuerpo de alta de un cliente con pasaporte unico. */
    public static Map<String, Object> clienteJson(String nombres, String apellidos, int nacionalidad) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nombres", nombres);
        m.put("apellidos", apellidos);
        m.put("nacionalidadId", nacionalidad);
        m.put("pasaporte", "PRB-" + SECUENCIA.incrementAndGet());
        m.put("fechaNacimiento", "1985-06-20");
        return m;
    }

    /** Crea un cliente por la API como el abogado de la sesion; falla si no es 201. */
    public static UUID cliente(ApiClient api, String nombres, String apellidos) {
        Resp r = api.post("/api/v1/clientes", clienteJson(nombres, apellidos, 2));
        if (r.status() != 201) {
            throw new IllegalStateException("Alta de cliente fallida: " + r.status() + " " + r.body());
        }
        return UUID.fromString(r.json().path("clienteId").asText());
    }

    /** Abre un expediente por la API; devuelve el cuerpo (detalle). */
    public static JsonNode expediente(ApiClient api, UUID clienteId, short modalidad) {
        Resp r = api.post("/api/v1/expedientes", Map.of("clienteId", clienteId.toString(), "modalidadId", modalidad));
        if (r.status() != 201) {
            throw new IllegalStateException("Apertura de expediente fallida: " + r.status() + " " + r.body());
        }
        return r.json();
    }

    public static UUID expedienteId(ApiClient api, UUID clienteId, short modalidad) {
        return UUID.fromString(expediente(api, clienteId, modalidad).path("id").asText());
    }

    /** Fecha de negocio de hoy en Panama, como la ve la BD. */
    public static LocalDate hoy() {
        return LocalDate.now(java.time.ZoneId.of("America/Panama"));
    }
}
